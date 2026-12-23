use k8s_openapi::api::core::v1::ConfigMapVolumeSource;
use k8s_openapi::api::core::v1::Container;
use k8s_openapi::api::core::v1::EnvVar;
use k8s_openapi::api::core::v1::KeyToPath;
use k8s_openapi::api::core::v1::PodSpec;
use k8s_openapi::api::core::v1::Volume;
use k8s_openapi::api::core::v1::VolumeMount;

const VOLUME_NAME: &str = "shulker-ca-bundle";
const TRUST_DIR: &str = "/trust";
const DEFAULT_KEY: &str = "ca-certificates.crt";
const DEFAULT_JAVA_TRUSTSTORE_PASSWORD: &str = "changeit";
const JAVA_TOOL_OPTIONS: &str = "JAVA_TOOL_OPTIONS";

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CaBundleConfig {
    pub config_map: String,
    pub key: String,
    pub java_truststore_key: Option<String>,
    pub java_truststore_password: String,
    pub java_truststore_type: Option<String>,
}

impl CaBundleConfig {
    pub fn from_env() -> Option<Self> {
        let config_map = std::env::var("SHULKER_CA_BUNDLE_CONFIGMAP").ok()?;
        let config_map = config_map.trim().to_string();
        if config_map.is_empty() {
            return None;
        }

        let key = env_nonempty("SHULKER_CA_BUNDLE_KEY").unwrap_or_else(|| DEFAULT_KEY.to_string());
        let java_truststore_key = env_nonempty("SHULKER_CA_BUNDLE_JAVA_TRUSTSTORE_KEY");
        let java_truststore_password = env_nonempty("SHULKER_CA_BUNDLE_JAVA_TRUSTSTORE_PASSWORD")
            .unwrap_or_else(|| DEFAULT_JAVA_TRUSTSTORE_PASSWORD.to_string());
        let java_truststore_type = env_nonempty("SHULKER_CA_BUNDLE_JAVA_TRUSTSTORE_TYPE");

        Some(Self {
            config_map,
            key,
            java_truststore_key,
            java_truststore_password,
            java_truststore_type,
        })
    }

    fn ssl_cert_file(&self) -> String {
        format!("{TRUST_DIR}/{}", self.key)
    }

    fn volume_items(&self) -> Vec<KeyToPath> {
        let mut items = vec![KeyToPath {
            key: self.key.clone(),
            path: self.key.clone(),
            ..KeyToPath::default()
        }];
        if let Some(java_key) = self.java_truststore_key.as_ref() {
            if java_key != &self.key {
                items.push(KeyToPath {
                    key: java_key.clone(),
                    path: java_key.clone(),
                    ..KeyToPath::default()
                });
            }
        }
        items
    }

    fn java_tool_options_flags(&self) -> Option<String> {
        let key = self.java_truststore_key.as_ref()?;
        let mut flags = format!(
            "-Djavax.net.ssl.trustStore={TRUST_DIR}/{key} -Djavax.net.ssl.trustStorePassword={}",
            self.java_truststore_password
        );
        if let Some(store_type) = self.java_truststore_type.as_ref() {
            flags.push_str(" -Djavax.net.ssl.trustStoreType=");
            flags.push_str(store_type);
        }
        Some(flags)
    }
}

fn env_nonempty(name: &str) -> Option<String> {
    std::env::var(name)
        .ok()
        .map(|value| value.trim().to_string())
        .filter(|value| !value.is_empty())
}

/// Inject the operator-configured CA bundle into every managed pod container.
/// No-op when `SHULKER_CA_BUNDLE_CONFIGMAP` is unset.
pub fn inject_from_env(pod_spec: &mut PodSpec) {
    if let Some(config) = CaBundleConfig::from_env() {
        inject(pod_spec, &config);
    }
}

pub fn inject(pod_spec: &mut PodSpec, config: &CaBundleConfig) {
    let volumes = pod_spec.volumes.get_or_insert_with(Vec::new);
    if !volumes.iter().any(|volume| volume.name == VOLUME_NAME) {
        volumes.push(Volume {
            name: VOLUME_NAME.to_string(),
            config_map: Some(ConfigMapVolumeSource {
                name: config.config_map.clone(),
                items: Some(config.volume_items()),
                ..ConfigMapVolumeSource::default()
            }),
            ..Volume::default()
        });
    }

    if let Some(init_containers) = pod_spec.init_containers.as_mut() {
        for container in init_containers {
            inject_container(container, config);
        }
    }

    for container in &mut pod_spec.containers {
        inject_container(container, config);
        inject_java_truststore(container, config);
    }
}

fn inject_container(container: &mut Container, config: &CaBundleConfig) {
    let mounts = container.volume_mounts.get_or_insert_with(Vec::new);
    push_mount(
        mounts,
        VolumeMount {
            name: VOLUME_NAME.to_string(),
            mount_path: TRUST_DIR.to_string(),
            read_only: Some(true),
            ..VolumeMount::default()
        },
    );
    // Alpine wget and many images ignore SSL_CERT_FILE and read the system
    // trust path instead. The bundle already includes the public CAs.
    push_mount(
        mounts,
        VolumeMount {
            name: VOLUME_NAME.to_string(),
            mount_path: "/etc/ssl/cert.pem".to_string(),
            sub_path: Some(config.key.clone()),
            read_only: Some(true),
            ..VolumeMount::default()
        },
    );
    push_mount(
        mounts,
        VolumeMount {
            name: VOLUME_NAME.to_string(),
            mount_path: "/etc/ssl/certs/ca-certificates.crt".to_string(),
            sub_path: Some(config.key.clone()),
            read_only: Some(true),
            ..VolumeMount::default()
        },
    );

    let env = container.env.get_or_insert_with(Vec::new);
    if !env.iter().any(|item| item.name == "SSL_CERT_FILE") {
        env.push(EnvVar {
            name: "SSL_CERT_FILE".to_string(),
            value: Some(config.ssl_cert_file()),
            ..EnvVar::default()
        });
    }
}

fn inject_java_truststore(container: &mut Container, config: &CaBundleConfig) {
    let Some(flags) = config.java_tool_options_flags() else {
        return;
    };

    let env = container.env.get_or_insert_with(Vec::new);
    if let Some(existing) = env.iter_mut().find(|item| item.name == JAVA_TOOL_OPTIONS) {
        let current = existing.value.clone().unwrap_or_default();
        existing.value = Some(merge_java_tool_options(&current, &flags));
        existing.value_from = None;
    } else {
        env.push(EnvVar {
            name: JAVA_TOOL_OPTIONS.to_string(),
            value: Some(flags),
            ..EnvVar::default()
        });
    }
}

fn merge_java_tool_options(current: &str, flags: &str) -> String {
    let current = current.trim();
    if current.is_empty() {
        return flags.to_string();
    }
    if current.split_whitespace().eq(flags.split_whitespace()) || current.contains(flags) {
        return current.to_string();
    }
    format!("{current} {flags}")
}

fn push_mount(mounts: &mut Vec<VolumeMount>, mount: VolumeMount) {
    if !mounts
        .iter()
        .any(|existing| existing.mount_path == mount.mount_path)
    {
        mounts.push(mount);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use k8s_openapi::api::core::v1::PodSpec;

    fn sample_config() -> CaBundleConfig {
        CaBundleConfig {
            config_map: "my-ca-bundle".to_string(),
            key: "ca-certificates.crt".to_string(),
            java_truststore_key: None,
            java_truststore_password: DEFAULT_JAVA_TRUSTSTORE_PASSWORD.to_string(),
            java_truststore_type: None,
        }
    }

    fn java_config() -> CaBundleConfig {
        CaBundleConfig {
            java_truststore_key: Some("truststore.jks".to_string()),
            ..sample_config()
        }
    }

    fn sample_pod(main_env: Option<Vec<EnvVar>>) -> PodSpec {
        PodSpec {
            init_containers: Some(vec![Container {
                name: "init-fs".to_string(),
                ..Container::default()
            }]),
            containers: vec![Container {
                name: "minecraft-server".to_string(),
                env: main_env,
                ..Container::default()
            }],
            ..PodSpec::default()
        }
    }

    fn projected_keys(pod_spec: &PodSpec) -> Vec<String> {
        pod_spec
            .volumes
            .as_ref()
            .unwrap()
            .iter()
            .find(|volume| volume.name == VOLUME_NAME)
            .unwrap()
            .config_map
            .as_ref()
            .unwrap()
            .items
            .as_ref()
            .unwrap()
            .iter()
            .map(|item| item.key.clone())
            .collect()
    }

    fn container_env<'a>(container: &'a Container, name: &str) -> Option<&'a str> {
        container
            .env
            .as_ref()
            .and_then(|env| env.iter().find(|item| item.name == name))
            .and_then(|item| item.value.as_deref())
    }

    #[test]
    fn injects_volume_mounts_and_ssl_cert_file() {
        let mut pod_spec = sample_pod(None);

        inject(&mut pod_spec, &sample_config());

        let volume = pod_spec
            .volumes
            .as_ref()
            .unwrap()
            .iter()
            .find(|volume| volume.name == VOLUME_NAME)
            .unwrap();
        assert_eq!(volume.config_map.as_ref().unwrap().name, "my-ca-bundle");
        assert_eq!(projected_keys(&pod_spec), vec!["ca-certificates.crt"]);

        for container in pod_spec
            .init_containers
            .as_ref()
            .unwrap()
            .iter()
            .chain(pod_spec.containers.iter())
        {
            let mounts = container.volume_mounts.as_ref().unwrap();
            assert!(mounts.iter().any(|mount| mount.mount_path == TRUST_DIR));
            assert!(mounts
                .iter()
                .any(|mount| mount.mount_path == "/etc/ssl/cert.pem"));
            assert_eq!(
                container_env(container, "SSL_CERT_FILE"),
                Some("/trust/ca-certificates.crt")
            );
        }
    }

    #[test]
    fn java_truststore_unset_is_noop() {
        let mut pod_spec = sample_pod(None);

        inject(&mut pod_spec, &sample_config());

        assert_eq!(projected_keys(&pod_spec), vec!["ca-certificates.crt"]);
        assert_eq!(
            container_env(&pod_spec.containers[0], JAVA_TOOL_OPTIONS),
            None
        );
        assert_eq!(
            container_env(
                &pod_spec.init_containers.as_ref().unwrap()[0],
                JAVA_TOOL_OPTIONS
            ),
            None
        );
    }

    #[test]
    fn java_truststore_sets_java_tool_options() {
        let mut pod_spec = sample_pod(None);

        inject(&mut pod_spec, &java_config());

        assert_eq!(
            projected_keys(&pod_spec),
            vec!["ca-certificates.crt", "truststore.jks"]
        );
        assert_eq!(
            container_env(&pod_spec.containers[0], JAVA_TOOL_OPTIONS),
            Some(
                "-Djavax.net.ssl.trustStore=/trust/truststore.jks -Djavax.net.ssl.trustStorePassword=changeit"
            )
        );
        assert_eq!(
            container_env(
                &pod_spec.init_containers.as_ref().unwrap()[0],
                JAVA_TOOL_OPTIONS
            ),
            None
        );
    }

    #[test]
    fn java_truststore_merges_existing_java_tool_options() {
        let mut pod_spec = sample_pod(Some(vec![EnvVar {
            name: JAVA_TOOL_OPTIONS.to_string(),
            value: Some("-javaagent:/server/libs/agent.jar".to_string()),
            ..EnvVar::default()
        }]));

        inject(&mut pod_spec, &java_config());

        assert_eq!(
            container_env(&pod_spec.containers[0], JAVA_TOOL_OPTIONS),
            Some(
                "-javaagent:/server/libs/agent.jar -Djavax.net.ssl.trustStore=/trust/truststore.jks -Djavax.net.ssl.trustStorePassword=changeit"
            )
        );
    }

    #[test]
    fn java_truststore_type_is_optional() {
        let mut without_type = sample_pod(None);
        inject(&mut without_type, &java_config());
        assert_eq!(
            container_env(&without_type.containers[0], JAVA_TOOL_OPTIONS),
            Some(
                "-Djavax.net.ssl.trustStore=/trust/truststore.jks -Djavax.net.ssl.trustStorePassword=changeit"
            )
        );

        let mut with_type = sample_pod(None);
        inject(
            &mut with_type,
            &CaBundleConfig {
                java_truststore_type: Some("JKS".to_string()),
                ..java_config()
            },
        );
        assert_eq!(
            container_env(&with_type.containers[0], JAVA_TOOL_OPTIONS),
            Some(
                "-Djavax.net.ssl.trustStore=/trust/truststore.jks -Djavax.net.ssl.trustStorePassword=changeit -Djavax.net.ssl.trustStoreType=JKS"
            )
        );
    }
}
