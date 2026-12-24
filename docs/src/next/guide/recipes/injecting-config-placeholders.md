# Injecting config placeholders

Plugin and proxy configuration often needs values that must not be baked
into patch archives, such as database passwords or forwarding secrets.
Shulker can substitute `@@VAR@@` placeholders in an explicit list of files
after patches are extracted.

Leave `configTemplates` unset to keep the existing init behaviour.

## Declaring files and secret sources

Set `config.configTemplates` on a `MinecraftServer`, `MinecraftServerFleet`
template, or `ProxyFleet` template:

- `files`: relative paths inside the server or proxy directory. Shulker
  never scans the directory tree.
- `env` / `envFrom`: standard Kubernetes environment sources passed only to
  the templating init container.

```yaml
apiVersion: shulkermc.io/v1alpha1
kind: MinecraftServerFleet
metadata:
  name: my-server
spec:
  clusterRef:
    name: my-cluster
  replicas: 1
  template:
    spec:
      clusterRef:
        name: my-cluster
      config:
        patches:
          - url: https://example.com/my-patch.tar.gz
        configTemplates:
          files:
            - plugins/MyPlugin/config.yml
            - server.properties
          envFrom:
            - secretRef:
                name: my-db-secret
          env:
            - name: FORWARDING_SECRET
              valueFrom:
                secretKeyRef:
                  name: my-proxy-secret
                  key: forwarding-secret
```

The same block is available on `ProxyFleet.spec.template.spec.config`.

## Placeholder syntax

Placeholders use `@@VAR_NAME@@`, where `VAR_NAME` matches `^[A-Z0-9_]+$`.
Substitution is a literal string replacement, so generated passwords may
contain `/`, `&`, `\`, `$`, quotes, and other special characters.

Shulker fails the init container when:

- a listed file is missing after patches are extracted
- a listed path is absolute or escapes the server directory
- a listed file contains `@@UNSET_VAR@@` and `UNSET_VAR` is not defined in
  the templating container environment

Logs report only the processed file count, or the relative file path and
missing variable name. Secret values are never written to logs.

Unlisted files are left untouched, even if they contain `@@SOMETHING@@`.

## Built-in `SERVER_TAG`

When `configTemplates.files` is set on a `MinecraftServer` or
`MinecraftServerFleet` template, Shulker injects `SERVER_TAG` into the
templating container. `@@SERVER_TAG@@` is then replaced with that value.

The value is the first non-empty entry in `spec.tags`. A server with
`tags: [lobby]` therefore receives `lobby`. A server with several tags uses
the first tag only. Proxy fleets do not define server tags, so they do not
receive this built-in value.

`@@SERVER_TAG@@` is useful when several patches share one base file. A
single-server patch can keep a literal value instead.
