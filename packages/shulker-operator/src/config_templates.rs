use std::env;
use std::fs;
use std::path::{Component, Path, PathBuf};

use k8s_openapi::api::core::v1::Container;
use k8s_openapi::api::core::v1::EnvVar;
use k8s_openapi::api::core::v1::PodSpec;
use k8s_openapi::api::core::v1::SecurityContext;
use k8s_openapi::api::core::v1::VolumeMount;
use shulker_crds::schemas::ConfigTemplatesSpec;

pub const INIT_CONTAINER_NAME: &str = "config-templates";
pub const FILES_ENV: &str = "SHULKER_CONFIG_TEMPLATE_FILES";
pub const ROOT_ENV: &str = "SHULKER_CONFIG_TEMPLATE_ROOT";
pub const OPERATOR_IMAGE_ENV: &str = "SHULKER_OPERATOR_IMAGE";
pub const BINARY_PATH: &str = "/shulker-config-templates";
pub const SERVER_TAG_ENV: &str = "SERVER_TAG";

const PLACEHOLDER_START: &str = "@@";

/// Returns the tag used for `@@SERVER_TAG@@`.
///
/// When a server has several tags, the first tag is used. An empty tag list
/// yields `None`, and a listed file that still contains `@@SERVER_TAG@@`
/// then fails with the usual missing-variable error.
pub fn server_tag_from_tags(tags: &[String]) -> Option<&str> {
    tags.iter()
        .map(|tag| tag.trim())
        .find(|tag| !tag.is_empty())
}

#[derive(Debug, thiserror::Error)]
pub enum ConfigTemplateError {
    #[error("config template path '{0}' is invalid")]
    InvalidPath(String),
    #[error("config template file '{0}' is missing")]
    MissingFile(String),
    #[error("config template file '{file}' references unset variable '{variable}'")]
    MissingVariable { file: String, variable: String },
    #[error("config template file '{0}' is not valid UTF-8")]
    InvalidUtf8(String),
    #[error("failed to read or write config template file '{path}': {source}")]
    Io {
        path: String,
        #[source]
        source: std::io::Error,
    },
    #[error("{OPERATOR_IMAGE_ENV} must be set when configTemplates.files is configured")]
    MissingOperatorImage,
}

pub fn operator_image_from_env() -> Option<String> {
    env::var(OPERATOR_IMAGE_ENV)
        .ok()
        .map(|value| value.trim().to_string())
        .filter(|value| !value.is_empty())
}

pub fn apply_to_pod_spec(
    pod_spec: &mut PodSpec,
    root_dir: &str,
    templates: Option<&ConfigTemplatesSpec>,
    operator_image: Option<&str>,
    security_context: SecurityContext,
    volume_mounts: Vec<VolumeMount>,
    server_tag: Option<&str>,
) -> Result<(), ConfigTemplateError> {
    let Some(templates) = templates.filter(|templates| !templates.files.is_empty()) else {
        return Ok(());
    };

    let image = operator_image
        .map(str::trim)
        .filter(|value| !value.is_empty())
        .ok_or(ConfigTemplateError::MissingOperatorImage)?
        .to_string();

    for relative_path in &templates.files {
        validate_relative_path(relative_path)?;
    }

    let mut env = vec![
        EnvVar {
            name: ROOT_ENV.to_string(),
            value: Some(root_dir.to_string()),
            ..EnvVar::default()
        },
        EnvVar {
            name: FILES_ENV.to_string(),
            value: Some(templates.files.join("\n")),
            ..EnvVar::default()
        },
    ];
    if let Some(extra_env) = templates.env.as_ref() {
        env.extend(extra_env.clone());
    }
    if let Some(tag) = server_tag.map(str::trim).filter(|tag| !tag.is_empty()) {
        env.push(EnvVar {
            name: SERVER_TAG_ENV.to_string(),
            value: Some(tag.to_string()),
            ..EnvVar::default()
        });
    }

    let container = Container {
        name: INIT_CONTAINER_NAME.to_string(),
        image: Some(image),
        image_pull_policy: Some("IfNotPresent".to_string()),
        command: Some(vec![BINARY_PATH.to_string()]),
        env: Some(env),
        env_from: templates.env_from.clone(),
        security_context: Some(security_context),
        volume_mounts: Some(volume_mounts),
        ..Container::default()
    };

    pod_spec
        .init_containers
        .get_or_insert_with(Vec::new)
        .push(container);

    Ok(())
}

pub fn run_from_env() -> Result<usize, ConfigTemplateError> {
    let root = env::var(ROOT_ENV).unwrap_or_else(|_| ".".to_string());
    let files = env::var(FILES_ENV).unwrap_or_default();
    let files: Vec<String> = files
        .lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
        .map(ToOwned::to_owned)
        .collect();

    if files.is_empty() {
        return Ok(0);
    }

    substitute_files(Path::new(&root), &files)
}

pub fn substitute_files(root: &Path, files: &[String]) -> Result<usize, ConfigTemplateError> {
    if files.is_empty() {
        return Ok(0);
    }

    let root = canonicalize_root(root)?;

    for relative_path in files {
        let target = resolve_target_path(&root, relative_path)?;
        if !target.is_file() {
            return Err(ConfigTemplateError::MissingFile(relative_path.clone()));
        }

        let original = fs::read_to_string(&target).map_err(|source| {
            if source.kind() == std::io::ErrorKind::InvalidData {
                ConfigTemplateError::InvalidUtf8(relative_path.clone())
            } else {
                ConfigTemplateError::Io {
                    path: relative_path.clone(),
                    source,
                }
            }
        })?;

        let rendered = substitute_placeholders(&original, relative_path)?;
        if rendered != original {
            fs::write(&target, rendered).map_err(|source| ConfigTemplateError::Io {
                path: relative_path.clone(),
                source,
            })?;
        }
    }

    Ok(files.len())
}

pub fn substitute_placeholders(
    input: &str,
    relative_path: &str,
) -> Result<String, ConfigTemplateError> {
    let mut output = String::with_capacity(input.len());
    let mut rest = input;

    while let Some(start) = rest.find(PLACEHOLDER_START) {
        output.push_str(&rest[..start]);
        let after_start = &rest[start + PLACEHOLDER_START.len()..];
        if let Some(end) = after_start.find(PLACEHOLDER_START) {
            let name = &after_start[..end];
            if is_placeholder_name(name) {
                let value = env::var(name).map_err(|_| ConfigTemplateError::MissingVariable {
                    file: relative_path.to_string(),
                    variable: name.to_string(),
                })?;
                output.push_str(&value);
                rest = &after_start[end + PLACEHOLDER_START.len()..];
                continue;
            }
        }

        output.push_str(PLACEHOLDER_START);
        rest = after_start;
    }

    output.push_str(rest);
    Ok(output)
}

pub fn validate_relative_path(relative_path: &str) -> Result<(), ConfigTemplateError> {
    if relative_path.is_empty() {
        return Err(ConfigTemplateError::InvalidPath(relative_path.to_string()));
    }

    let path = Path::new(relative_path);
    if path.is_absolute() {
        return Err(ConfigTemplateError::InvalidPath(relative_path.to_string()));
    }

    let mut saw_normal = false;
    for component in path.components() {
        match component {
            Component::Normal(_) => saw_normal = true,
            Component::CurDir => {}
            Component::ParentDir | Component::RootDir | Component::Prefix(_) => {
                return Err(ConfigTemplateError::InvalidPath(relative_path.to_string()));
            }
        }
    }

    if !saw_normal {
        return Err(ConfigTemplateError::InvalidPath(relative_path.to_string()));
    }

    Ok(())
}

fn canonicalize_root(root: &Path) -> Result<PathBuf, ConfigTemplateError> {
    fs::canonicalize(root).map_err(|source| ConfigTemplateError::Io {
        path: root.display().to_string(),
        source,
    })
}

fn resolve_target_path(root: &Path, relative_path: &str) -> Result<PathBuf, ConfigTemplateError> {
    validate_relative_path(relative_path)?;

    let candidate = root.join(relative_path);
    let resolved = if candidate.exists() {
        fs::canonicalize(&candidate).map_err(|source| ConfigTemplateError::Io {
            path: relative_path.to_string(),
            source,
        })?
    } else {
        candidate
    };

    if !resolved.starts_with(root) {
        return Err(ConfigTemplateError::InvalidPath(relative_path.to_string()));
    }

    Ok(resolved)
}

fn is_placeholder_name(name: &str) -> bool {
    !name.is_empty()
        && name
            .chars()
            .all(|ch| ch.is_ascii_uppercase() || ch.is_ascii_digit() || ch == '_')
}

#[cfg(test)]
mod tests {
    use super::*;
    use k8s_openapi::api::core::v1::{Container, EnvVar, PodSpec, SecurityContext, VolumeMount};
    use shulker_crds::schemas::ConfigTemplatesSpec;
    use std::fs;
    use std::sync::{Mutex, MutexGuard};

    static ENV_LOCK: Mutex<()> = Mutex::new(());

    struct EnvGuard {
        keys: Vec<String>,
        _lock: MutexGuard<'static, ()>,
    }

    impl EnvGuard {
        fn set(pairs: &[(&str, &str)]) -> Self {
            let lock = ENV_LOCK
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner());
            let mut keys = Vec::new();
            for (key, value) in pairs {
                env::set_var(key, value);
                keys.push((*key).to_string());
            }
            Self { keys, _lock: lock }
        }
    }

    impl Drop for EnvGuard {
        fn drop(&mut self) {
            for key in &self.keys {
                env::remove_var(key);
            }
        }
    }

    fn write_file(root: &Path, relative: &str, contents: &str) {
        let path = root.join(relative);
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent).unwrap();
        }
        fs::write(path, contents).unwrap();
    }

    #[test]
    fn substitutes_single_and_multiple_placeholders_across_listed_files() {
        let _env = EnvGuard::set(&[
            ("DB_PASSWORD", "db-secret"),
            ("REDIS_PASSWORD", "redis-secret"),
            ("FORWARDING_SECRET", "forward-secret"),
        ]);
        let dir = tempfile::tempdir().unwrap();
        write_file(
            dir.path(),
            "plugins/MyPlugin/config.yml",
            "password: @@DB_PASSWORD@@\nredis: @@REDIS_PASSWORD@@\n",
        );
        write_file(
            dir.path(),
            "velocity.toml",
            "secret = \"@@FORWARDING_SECRET@@\"\n",
        );
        write_file(dir.path(), "server.properties", "token=@@DB_PASSWORD@@\n");
        write_file(
            dir.path(),
            "config.json",
            "{\"password\":\"@@DB_PASSWORD@@\"}\n",
        );
        write_file(dir.path(), "forwarding.secret", "@@FORWARDING_SECRET@@\n");
        write_file(
            dir.path(),
            "plugins/Other/config.yml",
            "password: @@DB_PASSWORD@@\n",
        );

        let processed = substitute_files(
            dir.path(),
            &[
                "plugins/MyPlugin/config.yml".to_string(),
                "velocity.toml".to_string(),
                "server.properties".to_string(),
                "config.json".to_string(),
                "forwarding.secret".to_string(),
            ],
        )
        .unwrap();

        assert_eq!(processed, 5);
        assert_eq!(
            fs::read_to_string(dir.path().join("plugins/MyPlugin/config.yml")).unwrap(),
            "password: db-secret\nredis: redis-secret\n"
        );
        assert_eq!(
            fs::read_to_string(dir.path().join("velocity.toml")).unwrap(),
            "secret = \"forward-secret\"\n"
        );
        assert_eq!(
            fs::read_to_string(dir.path().join("server.properties")).unwrap(),
            "token=db-secret\n"
        );
        assert_eq!(
            fs::read_to_string(dir.path().join("config.json")).unwrap(),
            "{\"password\":\"db-secret\"}\n"
        );
        assert_eq!(
            fs::read_to_string(dir.path().join("forwarding.secret")).unwrap(),
            "forward-secret\n"
        );
        assert_eq!(
            fs::read_to_string(dir.path().join("plugins/Other/config.yml")).unwrap(),
            "password: @@DB_PASSWORD@@\n"
        );
    }

    #[test]
    fn substitutes_passwords_with_special_characters_literally() {
        let password = r#"p@ss/w&rd\with$quotes'"and%"#;
        let _env = EnvGuard::set(&[("DB_PASSWORD", password)]);
        let dir = tempfile::tempdir().unwrap();
        write_file(dir.path(), "config.yml", "password: '@@DB_PASSWORD@@'\n");

        substitute_files(dir.path(), &["config.yml".to_string()]).unwrap();

        assert_eq!(
            fs::read_to_string(dir.path().join("config.yml")).unwrap(),
            format!("password: '{password}'\n")
        );
    }

    #[test]
    fn missing_target_file_fails_fast() {
        let dir = tempfile::tempdir().unwrap();
        let err = substitute_files(dir.path(), &["missing.yml".to_string()]).unwrap_err();
        assert_eq!(
            err.to_string(),
            "config template file 'missing.yml' is missing"
        );
    }

    #[test]
    fn rejects_path_traversal_and_absolute_paths() {
        let dir = tempfile::tempdir().unwrap();
        write_file(dir.path(), "ok.yml", "value: 1\n");

        let traversal = substitute_files(dir.path(), &["../escape.yml".to_string()]).unwrap_err();
        assert_eq!(
            traversal.to_string(),
            "config template path '../escape.yml' is invalid"
        );

        let absolute = substitute_files(dir.path(), &["/etc/passwd".to_string()]).unwrap_err();
        assert_eq!(
            absolute.to_string(),
            "config template path '/etc/passwd' is invalid"
        );
    }

    #[test]
    fn missing_variable_fails_without_leaking_values() {
        let _env = EnvGuard::set(&[("PRESENT_SECRET", "super-secret-value")]);
        let dir = tempfile::tempdir().unwrap();
        write_file(
            dir.path(),
            "config.yml",
            "password: @@MISSING_VAR@@\nkept: @@PRESENT_SECRET@@\n",
        );

        let err = substitute_files(dir.path(), &["config.yml".to_string()]).unwrap_err();
        let message = err.to_string();
        assert_eq!(
            message,
            "config template file 'config.yml' references unset variable 'MISSING_VAR'"
        );
        assert!(!message.contains("super-secret-value"));
        assert_eq!(
            fs::read_to_string(dir.path().join("config.yml")).unwrap(),
            "password: @@MISSING_VAR@@\nkept: @@PRESENT_SECRET@@\n"
        );
    }

    #[test]
    fn apply_to_pod_spec_is_noop_without_files() {
        let mut pod_spec = PodSpec {
            init_containers: Some(vec![Container {
                name: "init-fs".to_string(),
                ..Container::default()
            }]),
            ..PodSpec::default()
        };

        apply_to_pod_spec(
            &mut pod_spec,
            "/config",
            None,
            Some("example.com/shulker-operator:test"),
            SecurityContext::default(),
            vec![],
            None,
        )
        .unwrap();

        assert_eq!(pod_spec.init_containers.as_ref().unwrap().len(), 1);
    }

    #[test]
    fn apply_to_pod_spec_adds_templating_container() {
        let mut pod_spec = PodSpec {
            init_containers: Some(vec![Container {
                name: "init-fs".to_string(),
                ..Container::default()
            }]),
            ..PodSpec::default()
        };
        let templates = ConfigTemplatesSpec {
            files: vec!["plugins/MyPlugin/config.yml".to_string()],
            env: Some(vec![EnvVar {
                name: "DB_PASSWORD".to_string(),
                value: Some("from-secret".to_string()),
                ..EnvVar::default()
            }]),
            env_from: None,
        };

        apply_to_pod_spec(
            &mut pod_spec,
            "/config",
            Some(&templates),
            Some("example.com/shulker-operator:test"),
            SecurityContext::default(),
            vec![VolumeMount {
                name: "server-config".to_string(),
                mount_path: "/config".to_string(),
                ..VolumeMount::default()
            }],
            Some("lobby"),
        )
        .unwrap();

        let containers = pod_spec.init_containers.as_ref().unwrap();
        assert_eq!(containers.len(), 2);
        assert_eq!(containers[1].name, INIT_CONTAINER_NAME);
        assert_eq!(
            containers[1].image.as_deref(),
            Some("example.com/shulker-operator:test")
        );
        let env = containers[1].env.as_ref().unwrap();
        assert!(env.iter().any(|item| item.name == FILES_ENV
            && item.value.as_deref() == Some("plugins/MyPlugin/config.yml")));
        assert!(env.iter().any(|item| item.name == "DB_PASSWORD"));
        assert!(env
            .iter()
            .any(|item| item.name == SERVER_TAG_ENV && item.value.as_deref() == Some("lobby")));
    }

    #[test]
    fn first_non_empty_tag_is_the_server_tag() {
        assert_eq!(
            server_tag_from_tags(&["lobby".to_string(), "hub".to_string()]),
            Some("lobby")
        );
        assert_eq!(
            server_tag_from_tags(&["".to_string(), "cme-pillars".to_string()]),
            Some("cme-pillars")
        );
        assert_eq!(server_tag_from_tags(&[]), None);
    }

    #[test]
    fn no_files_is_a_noop() {
        let dir = tempfile::tempdir().unwrap();
        write_file(dir.path(), "config.yml", "password: @@DB_PASSWORD@@\n");
        assert_eq!(substitute_files(dir.path(), &[]).unwrap(), 0);
        assert_eq!(
            fs::read_to_string(dir.path().join("config.yml")).unwrap(),
            "password: @@DB_PASSWORD@@\n"
        );
    }
}
