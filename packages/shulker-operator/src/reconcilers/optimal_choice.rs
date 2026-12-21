use shulker_crds::v1alpha1::minecraft_cluster::MinecraftCluster;

pub const CONFIG_MAP_KEY: &str = "optimal-choice.yml";
pub const PROXY_CONFIG_PATH: &str = "/server/optimal-choice.yml";
pub const SERVER_CONFIG_PATH: &str = "/config/optimal-choice.yml";

pub fn filled(value: &Option<String>) -> Option<String> {
    value.clone().filter(|item| !item.is_empty())
}

pub fn resolve_settings(
    resource_settings: &Option<String>,
    cluster: &MinecraftCluster,
) -> Option<String> {
    filled(resource_settings).or_else(|| filled(&cluster.spec.optimal_choice_settings))
}

pub fn resolve_config_path(
    path_override: &Option<String>,
    use_optimal_choice: bool,
    default_path: &str,
) -> Option<String> {
    filled(path_override).or_else(|| {
        if use_optimal_choice {
            Some(default_path.to_string())
        } else {
            None
        }
    })
}
