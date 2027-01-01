"""Read-only, bounded artifact presentation. No HTML rendering or trust claim."""
from collections import OrderedDict
import os, pathlib, stat, hashlib, threading, io
from provenance_native import presentation
from PIL import Image, ImageDraw, ImageOps
RASTERS={".png": "PNG",".jpg":"JPEG",".jpeg":"JPEG",".webp":"WEBP"}
HTML_EXT={".html",".htm"}
MODEL_EXT={".glb",".gltf",".obj",".stl",".usdz",".blend"}
ARTIFACT_EXT=HTML_EXT|MODEL_EXT
MAX_RASTER=8*1024*1024

def safe_parts(value):
    if not isinstance(value,str) or not value or len(value.encode("utf-8"))>240 or any(c in value for c in "\\:?#") or any(ord(c)<32 or ord(c)==127 for c in value):return None
    parts=value.split("/")
    return parts if all(x and not x.startswith(".") for x in parts) else None

def read_local(base,relative,limit,truncate=False):
    """Read regular, non-symlink file reached by safe relative components."""
    parts=safe_parts(relative)
    if not parts:return None
    fd=None;file_fd=None
    try:
        fd=os.open(base,os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW|os.O_CLOEXEC)
        for part in parts[:-1]:
            nxt=os.open(part,os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW|os.O_CLOEXEC,dir_fd=fd)
            os.close(fd);fd=nxt
        file_fd=os.open(parts[-1],os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK|os.O_CLOEXEC,dir_fd=fd)
        s=os.fstat(file_fd)
        if not stat.S_ISREG(s.st_mode) or (not truncate and s.st_size>limit):return None
        with os.fdopen(file_fd,"rb") as f:
            file_fd=None;data=f.read(limit if truncate else limit+1)
            end=os.fstat(f.fileno())
            if (s.st_dev,s.st_ino,s.st_size,s.st_mtime_ns,s.st_ctime_ns)!=(end.st_dev,end.st_ino,end.st_size,end.st_mtime_ns,end.st_ctime_ns):return None
        return data if len(data)<=limit else None
    except OSError:return None
    finally:
        if file_fd is not None:os.close(file_fd)
        if fd is not None:os.close(fd)

def source_candidates(p):
    # Contract names for cache invalidation only; native core owns all decisions.
    return [(p.name+s) for s in (".artifact.json",".provenance.json",".passport.json")]+[(p.stem+s) for s in (".artifact.json",".provenance.json",".passport.json")]+["artifact.json","manifest.json"]

def inspect(p):
    try:return presentation(p)["fields"]
    except (OSError,RuntimeError,ValueError):return {}

def raster(p,rel):
    if not rel:return None
    raw=read_local(p.parent,rel,MAX_RASTER)
    if raw is None:return None
    try:
        with Image.open(io.BytesIO(raw),formats=[RASTERS[pathlib.Path(rel).suffix.lower()]]) as img:
            if img.width>4096 or img.height>4096 or img.width*img.height>16_000_000:return None
            img.thumbnail((48,48),Image.Resampling.LANCZOS)
            bg=Image.new("RGBA",(48,48),(0,0,0,0));bg.alpha_composite(img.convert("RGBA"),((48-img.width)//2,(48-img.height)//2))
            return bg.tobytes()
    except (OSError,ValueError,Image.DecompressionBombError,KeyError):return None

def fallback(identity,kind):
    """Native raster glyph and deterministic color; no file content execution."""
    palette=[(48,94,145),(129,76,140),(27,112,109),(153,91,37),(83,95,151),(59,113,71),(157,61,92),(67,96,115)]
    h=hashlib.blake2b(identity.encode("utf-8",errors="surrogatepass"),digest_size=16).digest()
    bg=palette[h[0]%len(palette)]
    im=Image.new("RGBA",(48,48),(0,0,0,0));d=ImageDraw.Draw(im)
    d.rounded_rectangle((1,1,46,46),radius=11,fill=bg+(255,))
    fg=(242,244,248,255)
    if kind=="model":
        d.polygon([(24,9),(37,16),(37,31),(24,39),(11,31),(11,16)],outline=fg,width=2)
        d.line([(11,16),(24,24),(37,16)],fill=fg,width=2);d.line([(24,24),(24,39)],fill=fg,width=2)
    elif kind=="dashboard":
        for x,height in [(13,12),(22,20),(31,27)]:d.rounded_rectangle((x,36-height,x+5,36),radius=2,fill=fg)
    elif kind=="slides":
        d.rounded_rectangle((10,12,38,32),radius=2,outline=fg,width=2);d.line((15,37,33,37),fill=fg,width=2);d.polygon([(21,17),(21,27),(29,22)],fill=fg)
    elif kind=="report":
        d.rounded_rectangle((12,8,35,39),radius=3,outline=fg,width=2)
        for y in (17,23,29):d.line((17,y,30,y),fill=fg,width=2)
    elif kind=="code":
        d.line([(19,14),(10,24),(19,34)],fill=fg,width=3);d.line([(29,14),(38,24),(29,34)],fill=fg,width=3);d.line((27,12,21,36),fill=fg,width=2)
    elif kind=="interactive":
        d.ellipse((10,10,38,38),outline=fg,width=2);d.line((24,14,24,34),fill=fg,width=2);d.line((14,24,34,24),fill=fg,width=2)
    else:
        d.rounded_rectangle((9,12,39,35),radius=3,outline=fg,width=2);d.line((9,19,39,19),fill=fg,width=2);d.ellipse((13,15,16,18),fill=fg)
    # Tiny, stable 4-bit visual signature to distinguish same-kind artifacts.
    for i in range(4):
        if h[1]&(1<<i):d.ellipse((15+i*5,41,18+i*5,44),fill=fg)
    return im.tobytes()

class Cache:
    def __init__(self,capacity=256):self.capacity=capacity;self.entries=OrderedDict();self.lock=threading.Lock()
    def _stamp(self,p):
        try:
            s=p.lstat();return (s.st_mode,s.st_dev,s.st_mtime_ns,s.st_ctime_ns,s.st_size,s.st_ino)
        except OSError:return None
    def _asset_stamp(self,p,rel):
        parts=safe_parts(rel);out=[]
        if not parts:return None
        for part in parts:
            p=p/part;v=self._stamp(p)
            if v is None or stat.S_ISLNK(v[0]):return None
            out.append(v)
        return tuple(out)
    def get(self,p):
        p=pathlib.Path(p);key=str(p)
        fingerprint=(self._stamp(p),tuple(self._stamp(p.parent/f) for f in source_candidates(p)))
        with self.lock:
            old=self.entries.get(key)
            if old and old[0]==fingerprint and old[1]==tuple(self._asset_stamp(p.parent,r) for r in old[2]):
                self.entries.move_to_end(key);return old[3]
        try:record=presentation(p)
        except (OSError,RuntimeError,ValueError):record={"fields":{},"conflicts":["engine"]}
        m=record["fields"];kind=m.get("kind","model" if p.suffix.lower() in MODEL_EXT else "web")
        assets=[m[k] for k in ("icon","preview") if k in m]
        asset_stamps=tuple(self._asset_stamp(p.parent,r) for r in assets)
        px=None
        for r in assets:
            px=raster(p,r)
            if px:break
        result=(m,px or (fallback(m.get("artifact_id",key),kind) if m or p.suffix.lower() in ARTIFACT_EXT else None))
        # Invalid/missing raster may become valid without a sidecar change;
        # don't retain negative asset decisions whose path is not returned by core.
        if "icon" in record["conflicts"] or "preview" in record["conflicts"] or "engine" in record["conflicts"]:return result
        after=(self._stamp(p),tuple(self._stamp(p.parent/f) for f in source_candidates(p)))
        if fingerprint!=after or asset_stamps!=tuple(self._asset_stamp(p.parent,r) for r in assets):return ({},fallback(key,kind) if p.suffix.lower() in ARTIFACT_EXT else None)
        with self.lock:
            self.entries[key]=(fingerprint,asset_stamps,assets,result)
            self.entries.move_to_end(key)
            while len(self.entries)>self.capacity:self.entries.popitem(last=False)
        return result


# Ordinary image previews are separate from provenance, never versions or trust.
# Limit compressed bytes, format, dimensions, decoded pixels and cache memory.
PHOTO_FORMATS={**RASTERS,".gif":"GIF",".bmp":"BMP",".tif":"TIFF",".tiff":"TIFF"}
MAX_PHOTO_BYTES=16*1024*1024
MAX_PHOTO_PIXELS=24_000_000

class PhotoCache:
    def __init__(self,capacity=256):
        self.capacity=capacity;self.entries=OrderedDict();self.lock=threading.Lock()
    def stamp(self,p):
        try:
            s=p.lstat()
            if not stat.S_ISREG(s.st_mode):return None
            return (s.st_dev,s.st_ino,s.st_size,s.st_mtime_ns,s.st_ctime_ns)
        except OSError:return None
    def get(self,p):
        p=pathlib.Path(p);key=str(p);fmt=PHOTO_FORMATS.get(p.suffix.lower());before=self.stamp(p)
        if not fmt or not before or before[2]>MAX_PHOTO_BYTES:return None
        with self.lock:
            old=self.entries.get(key)
            if old and old[0]==before:
                self.entries.move_to_end(key);return old[1]
        px=None
        raw=read_local(p.parent,p.name,MAX_PHOTO_BYTES)
        if raw:
            try:
                with Image.open(io.BytesIO(raw),formats=[fmt]) as im:
                    if im.width<=8192 and im.height<=8192 and im.width*im.height<=MAX_PHOTO_PIXELS:
                        # JPEG draft reduces decode cost. Other formats stay bounded.
                        im.draft("RGB",(96,96))
                        oriented=ImageOps.exif_transpose(im)
                        oriented.thumbnail((48,48),Image.Resampling.LANCZOS)
                        bg=Image.new("RGBA",(48,48),(0,0,0,0))
                        bg.alpha_composite(oriented.convert("RGBA"),((48-oriented.width)//2,(48-oriented.height)//2))
                        px=bg.tobytes()
            except (OSError,ValueError,Image.DecompressionBombError,SyntaxError):pass
        if before!=self.stamp(p):return None
        with self.lock:
            self.entries[key]=(before,px);self.entries.move_to_end(key)
            while len(self.entries)>self.capacity:self.entries.popitem(last=False)
        return px
