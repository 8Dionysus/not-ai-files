//! No daemon, no network, no paths or identifiers in the exported snapshot.
use serde::Serialize;
use std::{collections::{BTreeMap,VecDeque},fs,path::Path,sync::{Mutex,atomic::{AtomicU64,Ordering}},time::{Duration,Instant}};

pub const WINDOW:usize=256;
#[derive(Default)]
struct Series { samples:VecDeque<u64>, total:u64 }
#[derive(Serialize,Clone,Debug,PartialEq)]
pub struct Quantiles { pub n:usize,pub total:u64,pub p50_us:u64,pub p95_us:u64,pub p99_us:u64 }
impl Series {
    fn add(&mut self,v:u64){if self.samples.len()==WINDOW{self.samples.pop_front();}self.samples.push_back(v);self.total=self.total.saturating_add(1);}
    fn summary(&self)->Option<Quantiles>{
        let mut a:Vec<_>=self.samples.iter().copied().collect();if a.is_empty(){return None}a.sort_unstable();
        let pick=|p:usize|a[(a.len()*p).div_ceil(100)-1];
        Some(Quantiles{n:a.len(),total:self.total,p50_us:pick(50),p95_us:pick(95),p99_us:pick(99)})
    }
}
#[derive(Serialize,Clone,Debug)]
pub struct System {pub cpu_pct:Option<f64>,pub temperature_avg_c:Option<f64>,pub temperature_max_c:Option<f64>,pub cpu_max_current_mhz:Option<u64>,pub swap_used:Option<u64>,pub ram_total:Option<u64>,pub ram_available:Option<u64>,pub process_rss:Option<u64>,pub disk_total:Option<u64>,pub disk_available:Option<u64>,pub rx_bps:Option<u64>,pub tx_bps:Option<u64>}
#[derive(Default)]
struct Last { at:Option<Instant>,cpu:Option<(u64,u64)>,net:Option<(u64,u64)>,system:Option<System> }
#[derive(Serialize)]
pub struct Snapshot {pub schema:u8,pub scope:&'static str,pub system:System,pub latency:BTreeMap<&'static str,Quantiles>,pub cache_hits:u64,pub cache_misses:u64}
#[derive(Default)]
pub struct Metrics {
    // Callers supply a fixed set of operation names, never user paths.
    series:Mutex<BTreeMap<&'static str,Series>>, hits:AtomicU64, misses:AtomicU64,last:Mutex<Last>,
}
impl Metrics {
    pub fn observe(&self,op:&'static str,t:Duration){
        let mut s=self.series.lock().unwrap();
        if s.len()<32||s.contains_key(op){s.entry(op).or_default().add(t.as_micros().min(u64::MAX as u128) as u64);}
    }
    pub fn cache(&self,hit:bool){(if hit{&self.hits}else{&self.misses}).fetch_add(1,Ordering::Relaxed);}
    pub fn snapshot(&self,disk:&Path)->Snapshot{
        Snapshot{schema:1,scope:"linux-host",system:self.sample(disk),latency:self.series.lock().unwrap().iter().filter_map(|(&k,v)|v.summary().map(|x|(k,x))).collect(),cache_hits:self.hits.load(Ordering::Relaxed),cache_misses:self.misses.load(Ordering::Relaxed)}
    }
    fn sample(&self,disk:&Path)->System{
        let mut last=self.last.lock().unwrap();
        let now=Instant::now();let elapsed=last.at.map(|t|now.duration_since(t));
        if elapsed.is_some_and(|t|t<Duration::from_millis(250)){if let Some(v)=&last.system{return v.clone()}}
        let current_cpu=fs::read_to_string("/proc/stat").ok().and_then(|s|cpu(&s));
        let current_net=fs::read_to_string("/proc/net/dev").ok().and_then(|s|network(&s));
        let usable=elapsed.filter(|t|*t<=Duration::from_secs(15));
        let cpu_pct=usable.and_then(|_|{let (a,b)=current_cpu?;let (pa,pb)=last.cpu?;let total=a.checked_sub(pa)?;let idle=b.checked_sub(pb)?; (total>0&&idle<=total).then(||100.0*(total-idle) as f64/total as f64)});
        let rate=|n:u64,old:u64|->Option<u64>{Some((n.checked_sub(old)? as f64/usable?.as_secs_f64()) as u64)};
        let rates=current_net.zip(last.net).and_then(|((r,t),(pr,pt))|Some((rate(r,pr)?,rate(t,pt)?)));
        let mem=fs::read_to_string("/proc/meminfo").unwrap_or_default();
        let process=fs::read_to_string("/proc/self/status").unwrap_or_default();
        let space=rustix::fs::statvfs(disk).ok();
        let temperatures=temperatures(Path::new("/sys/class/hwmon"));
        let frequency=frequency(Path::new("/sys/devices/system/cpu/cpufreq"));
        let v=System{cpu_pct,temperature_avg_c:temperatures.map(|v|v.0),temperature_max_c:temperatures.map(|v|v.1),cpu_max_current_mhz:frequency,swap_used:kib(&mem,"SwapTotal:").zip(kib(&mem,"SwapFree:")).and_then(|(t,f)|t.checked_sub(f)),ram_total:kib(&mem,"MemTotal:"),ram_available:kib(&mem,"MemAvailable:"),process_rss:kib(&process,"VmRSS:"),disk_total:space.as_ref().map(|s|s.f_blocks.saturating_mul(s.f_frsize)),disk_available:space.as_ref().map(|s|s.f_bavail.saturating_mul(s.f_frsize)),rx_bps:rates.map(|r|r.0),tx_bps:rates.map(|r|r.1)};
        *last=Last{at:Some(now),cpu:current_cpu,net:current_net,system:Some(v.clone())};v
    }
}
/// Available hwmon readings, not a guessed CPU-only temperature. Omit invalid sensors.
fn temperatures(root:&Path)->Option<(f64,f64)>{
    let mut values=Vec::new();
    for dir in fs::read_dir(root).ok()?.flatten().take(64){
        if let Ok(files)=fs::read_dir(dir.path()){
            for f in files.flatten().take(256){
                let n=f.file_name();let n=n.to_string_lossy();
                if n.strip_prefix("temp").and_then(|x|x.strip_suffix("_input")).is_some_and(|i|!i.is_empty()&&i.bytes().all(|c|c.is_ascii_digit())){
                    if let Some(v)=fs::read_to_string(f.path()).ok().and_then(|s|s.trim().parse::<i64>().ok()).filter(|v|(-40000..=160000).contains(v)){
                        values.push(v as f64/1000.);
                    }
                }
            }
        }
    }
    if values.is_empty(){return None}Some((values.iter().sum::<f64>()/values.len() as f64,values.into_iter().fold(f64::NEG_INFINITY,f64::max)))
}
/// Maximum current cpufreq policy frequency, not maximum advertised boost.
fn frequency(root:&Path)->Option<u64>{
    fs::read_dir(root).ok()?.flatten().take(256).filter(|d|d.file_name().to_string_lossy().starts_with("policy"))
    .filter_map(|f|fs::read_to_string(f.path().join("scaling_cur_freq")).ok()?.trim().parse::<u64>().ok().filter(|v|*v>0)).max().map(|khz|khz/1000)
}
fn kib(s:&str,key:&str)->Option<u64>{s.lines().find_map(|l|l.strip_prefix(key)).and_then(|l|l.split_whitespace().next()?.parse::<u64>().ok()).map(|n|n.saturating_mul(1024))}
fn cpu(s:&str)->Option<(u64,u64)>{let fields:Vec<_>=s.lines().next()?.strip_prefix("cpu ")?.split_whitespace().take(8).map(str::parse::<u64>).collect::<Result<_,_>>().ok()?;if fields.len()<4{return None}Some((fields.iter().sum(),fields[3]+fields.get(4).copied().unwrap_or_default()))}
fn network(s:&str)->Option<(u64,u64)>{let mut r=0u64;let mut t=0u64;let mut found=false;for l in s.lines().skip(2){let (name,rest)=l.split_once(':')?;if name.trim()=="lo"{continue}let v:Vec<_>=rest.split_whitespace().collect();r=r.checked_add(v.first()?.parse().ok()?)?;t=t.checked_add(v.get(8)?.parse().ok()?)?;found=true}found.then_some((r,t))}
#[cfg(test)]mod tests{
use super::*;
#[test]fn bounded_percentiles(){let m=Metrics::default();for us in 1..=300{m.observe("list",Duration::from_micros(us))}let s=m.snapshot(Path::new("/"));let q=&s.latency["list"];assert_eq!((q.n,q.total,q.p50_us,q.p95_us,q.p99_us),(256,300,172,288,298));}
#[test]fn parsers(){assert_eq!(cpu("cpu 10 1 2 50 5 1 2 3 999 999"),Some((74,55)));assert_eq!(kib("MemTotal:  100 kB","MemTotal:"),Some(102400));assert_eq!(network("header\nheader\nlo: 99 0 0 0 0 0 0 0 99\neth: 10 0 0 0 0 0 0 0 20"),Some((10,20)));}
#[test]fn sensors_fixture(){
    let root=std::env::temp_dir().join(format!("abyss-metrics-sensors-{}",std::process::id()));let _=fs::remove_dir_all(&root);
    let h=root.join("hwmon0");fs::create_dir_all(&h).unwrap();fs::write(h.join("temp1_input"),"42000").unwrap();fs::write(h.join("temp2_input"),"62000").unwrap();fs::write(h.join("temp3_input"),"-273000").unwrap();
    assert_eq!(temperatures(&root),Some((52.,62.)));
    let p=root.join("policy0");fs::create_dir_all(&p).unwrap();fs::write(p.join("scaling_cur_freq"),"3500000").unwrap();assert_eq!(frequency(&root),Some(3500));fs::remove_dir_all(root).unwrap();
}
#[test]fn cache_and_missing(){let m=Metrics::default();m.cache(true);m.cache(false);let s=m.snapshot(Path::new("/"));assert_eq!((s.cache_hits,s.cache_misses),(1,1));assert!(s.system.cpu_pct.is_none());assert!(s.latency.is_empty());}
}
