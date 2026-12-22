use shulker_operator::config_templates;

fn main() {
    match config_templates::run_from_env() {
        Ok(0) => {}
        Ok(processed) => {
            println!("Config template substitution: processed {processed} file(s)");
        }
        Err(error) => {
            eprintln!("{error}");
            std::process::exit(1);
        }
    }
}
