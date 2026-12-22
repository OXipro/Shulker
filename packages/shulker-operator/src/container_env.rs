use k8s_openapi::api::core::v1::EnvVar;

pub const SHULKER_ENV_PREFIX: &str = "SHULKER_";

pub fn append_user_env(env: &mut Vec<EnvVar>, user_env: &[EnvVar]) {
    env.extend(
        user_env
            .iter()
            .filter(|item| !item.name.starts_with(SHULKER_ENV_PREFIX))
            .cloned(),
    );
}

#[cfg(test)]
mod tests {
    use k8s_openapi::api::core::v1::{EnvVar, EnvVarSource, SecretKeySelector};

    use super::append_user_env;

    #[test]
    fn append_user_env_keeps_reserved_shulker_vars() {
        let mut env = vec![EnvVar {
            name: "SHULKER_CLUSTER_NAME".to_string(),
            value: Some("my-cluster".to_string()),
            ..EnvVar::default()
        }];
        let user_env = vec![
            EnvVar {
                name: "SHULKER_CLUSTER_NAME".to_string(),
                value: Some("hijacked".to_string()),
                ..EnvVar::default()
            },
            EnvVar {
                name: "DB_PASSWORD".to_string(),
                value_from: Some(EnvVarSource {
                    secret_key_ref: Some(SecretKeySelector {
                        name: "my-db-secret".to_string(),
                        key: "password".to_string(),
                        ..SecretKeySelector::default()
                    }),
                    ..EnvVarSource::default()
                }),
                ..EnvVar::default()
            },
        ];

        append_user_env(&mut env, &user_env);

        assert_eq!(
            env.iter()
                .filter(|item| item.name == "SHULKER_CLUSTER_NAME")
                .count(),
            1
        );
        assert_eq!(
            env.iter()
                .find(|item| item.name == "SHULKER_CLUSTER_NAME")
                .and_then(|item| item.value.as_deref()),
            Some("my-cluster")
        );
        assert!(env.iter().any(|item| item.name == "DB_PASSWORD"
            && item
                .value_from
                .as_ref()
                .and_then(|source| source.secret_key_ref.as_ref())
                .map(|secret| secret.name.as_str())
                == Some("my-db-secret")));
    }
}
