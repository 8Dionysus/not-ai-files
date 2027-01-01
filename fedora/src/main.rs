fn main()->anyhow::Result<()>{notai_files::cli(std::env::args_os().skip(1).collect())}
