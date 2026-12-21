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

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CaBundleConfig {
    pub config_map: String,
    pub key: String,
}

impl CaBundleConfig {
    pub fn from_env() -> Option<Self> {
        let config_map = std::env::var("SHULKER_CA_BUNDLE_CONFIGMAP").ok()?;
        let config_map = config_map.trim().to_string();
        if config_map.is_empty() {
            return None;
        }

        let key = std::env::var("SHULKER_CA_BUNDLE_KEY")
            .ok()
            .map(|value| value.trim().to_string())
            .filter(|value| !value.is_empty())
            .unwrap_or_else(|| DEFAULT_KEY.to_string());

        Some(Self { config_map, key })
    }

    fn ssl_cert_file(&self) -> String {
        format!("{TRUST_DIR}/{}", self.key)
    }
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
                items: Some(vec![KeyToPath {
                    key: config.key.clone(),
                    path: config.key.clone(),
                    ..KeyToPath::default()
                }]),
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
            config_map: "xinet-ca-bundle".to_string(),
            key: "ca-certificates.crt".to_string(),
        }
    }

    #[test]
    fn injects_volume_mounts_and_ssl_cert_file() {
        let mut pod_spec = PodSpec {
            init_containers: Some(vec![Container {
                name: "init-fs".to_string(),
                ..Container::default()
            }]),
            containers: vec![Container {
                name: "minecraft-server".to_string(),
                ..Container::default()
            }],
            ..PodSpec::default()
        };

        inject(&mut pod_spec, &sample_config());

        let volume = pod_spec
            .volumes
            .as_ref()
            .unwrap()
            .iter()
            .find(|volume| volume.name == VOLUME_NAME)
            .unwrap();
        assert_eq!(volume.config_map.as_ref().unwrap().name, "xinet-ca-bundle");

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
                container
                    .env
                    .as_ref()
                    .unwrap()
                    .iter()
                    .find(|item| item.name == "SSL_CERT_FILE")
                    .unwrap()
                    .value
                    .as_deref(),
                Some("/trust/ca-certificates.crt")
            );
        }
    }
}
