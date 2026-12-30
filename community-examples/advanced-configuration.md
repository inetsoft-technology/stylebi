# Advanced Configuration

The vast majority of the configuration variables should be left as the defaults in the [example Docker Compose file](./docker-compose.yaml). The main exception would be to change the master password variable, or the initial administrator password.

## Configuration

The server and scheduler services share a common, top-level configuration in `/var/lib/inetsoft/config/inetsoft.yaml`. You can create this file and mount it in the service containers at this path, or you can define the properties in environment variables.

Additionally, the following environment variables are used:

`INETSOFT_MASTER_PASSWORD`
: This environment variable should be set on the storage, server, and scheduler containers. This variable contains a password that is used to create a PBKDF2 encryption key for storing sensitive information.

`INETSOFT_ADMIN_PASSWORD`
: This environment variable must be set on the storage container to set the initial administrator password. There is no default — the server will not start without it.

### YAML Configuration

The `/var/lib/inetsoft/config/inetsoft.yaml` file contains the static configuration shared by all containers that is required to start any of the services.

> There are more configuration settings than are documented here, but they are only used for Enterprise features.

An example configuration file can be found at [community-examples/inetsoft.yaml](./inetsoft.yaml) in this repository. This contains the configuration equivalent to the environment variables in the [sample Docker compose file](./docker-compose.yaml).

#### Top Level Properties

There is one top-level property, `pluginDirectory`, that specifies the path to the local directory where plugins will be unpacked. The location is arbitrary, but it is recommended to be `/var/lib/inetsoft/plugins`. This can be left in the containers' ephemeral storage since it is just a local cache.

```yaml
pluginDirectory: "/var/lib/inetsoft/plugins"
```

#### Cluster Properties

These properties are used to configure the internal Apache Ignite cluster used by the application services. For most cases, the default values are sufficient.

```yaml
cluster:
  portNumber: 5701
  outboundPortNumber: 0
  multicastEnabled: true
  multicastAddress: "224.2.2.3"
  multicastPort: 54327
  tcpEnabled: false
  tcpMembers:
    - "server:5701"
    - "scheduler:5701"
  caKeyFile: "/var/lib/inetsoft/certs/root.key"
  caKey: |
    -----BEGIN ENCRYPTED PRIVATE KEY-----
    ...
    -----END ENCRYPTED PRIVATE KEY-----
  caCertificateFile: "/var/lib/inetsoft/certs/root.crt"
  caKeyPassword: "password"
  caCertificate: |
    -----BEGIN CERTIFICATE-----
    ...
    -----END CERTIFICATE-----
```

Property | Description | Required | Default Value
--- | --- |----------| ---
`portNumber` | The default port number to which the Ignite cluster will be bound. This port should not be exposed. In most cases, this can be left as the default value. | No | `5701`
`outboundPortNumber` | The outbuild port number that the Ignite cluster will be buiild. If set to 0, any available user port will be used. This port should not be exposed. In most cases, this can be left as the default value. | No | `0`
`multicastEnabled` | A flag that indicates if multicast discovery is enabled. In most cases, multicast discovery is sufficient. | No | `true`
`multicastAddress` | The multicast broadcast address used for discovery. | No | `224.2.2.3`
`multicastPort` | The multicast broadcast port number used for discovery. | No | `54327`
`tcpEnabled` | A flag that determines if TCP discovery is enabled. This mode should only be necessary when multicast discovery is not possible. | No | `false`
`tcpMembers` | The hostnames or IP addresses and port numbers of the TCP discovery members. | No | None
`caKeyFile` | The path to the root CA private key file. | No | None
`caKey` | The contents of the root CA private key. This may be used instead of the `caKeyFile` property. If this property is specified using an environment variable, it will be encrypted using the master password PBKDF2 key if saved to disk. | No | None
`caKeyPassword` | The password for the root CA private key. If this property is specifed using an environment variable, it will be encrypted using the master password PBKDF2 key if saved to disk. | No | None
`caKeyPasswordFile` | The path to a file that contains the password for the root CA private key. This may be used instead of the `caKeyPassword` property, which wins if both are set. Line breaks at the end of the file are ignored, any other white space is part of the password. | No | None
`caCertificateFile` | The path to the root CA certificate file. This is used to generate SSL certificates for the cluster nodes and clients. | No | None
`caCertificate` | The contents of the root CA certificate file. This may be used instead of the `caKeyFile` property. | No | None
`singleNode` | Run a single node that listens only on the loopback address, so no TLS is needed. All services must run on the same host and share the installation. | No | `false`
`tlsDisabled` | Run a cluster without TLS. Nothing then authenticates the nodes that join, so any node that can reach the discovery port can join, and the thin-client port is unauthenticated too. A warning is logged on every start. TLS is off even if the CA settings are complete. | No | `false`

A cluster (`singleNode` is `false`) requires TLS. The root CA private key, private key password, and certificate must be supplied to all containers. A node does not start if they are missing or cannot be used, unless `tlsDisabled` is `true`. The error message names the reason, for example a wrong password, a private key that is not encrypted or not an RSA key, a certificate without a common name (CN), or an expired certificate.

Each node signs its own certificate with the CA and keeps it in `node.jks` and `trust.jks` in its home directory. On every start, a node replaces these files if the certificate has expired, if the files are damaged, or if they do not belong to the configured CA and password, so they never have to be deleted by hand. Certificates of further CAs that you add to `trust.jks` are kept as long as the file also holds the configured CA certificate; their subjects are logged on every start. A container that runs a scheduled cloud task does not get the CA private key or its password. The server issues it a certificate that expires one hour after the task timeout (`schedule.task.timeout`), or with the CA if that is earlier.

Each server node also listens on the Ignite thin-client port (`10800` or the next free port up to `10900`). The other nodes of the cluster use it to detect a split cluster. This port should not be exposed. When the cluster uses TLS, a client of this port must present a certificate signed by the cluster CA. If `tlsDisabled` is `true` the port is unauthenticated: anyone who can reach it can read cluster data and node attributes. Nodes that only run scheduled cloud tasks (client mode) do not open it, and no node opens the Ignite binary REST port (`11211`).

Node attributes, which every node and thin client of the cluster can read, do not contain environment variables or Java system properties. They do contain the JVM arguments of the node, and this cannot be turned off. Do not put passwords or other secrets in JVM arguments, whether they are passed with `-D`, `JAVA_OPTS`, `JAVA_TOOL_OPTIONS`, the `schedule.java.opts` property or `-DinetsoftConfig.*` overrides.

**Replacing the CA:** how to do this depends on the private key.

- A CA certificate that is renewed with the **same key** can be rolled out: replace the certificate on one node after the other and restart it. Restarted nodes and nodes that still use the old certificate accept each other until the old certificate expires.
- A CA with a **new key** needs all nodes to be stopped, including the scheduler, before the CA files or settings are replaced. A node reads them on every start and makes its certificate again, so a node or scheduler that restarts with the new CA while others still run with the old one cannot join them.

**Upgrading:** an existing installation with more than one node, or with a default `inetsoft.yaml` (which is cluster mode), and no CA settings no longer starts. Before upgrading, configure the CA settings, set `singleNode` to `true` for a single node, or set `tlsDisabled` to `true` (environment variable `INETSOFTCONFIG_CLUSTER_TLSDISABLED`). Nodes with TLS and nodes without it cannot join the same cluster, so stop all nodes when turning TLS on or off. This includes an upgrade of a cluster that has complete CA settings and `tlsDisabled` set to `true`: earlier versions used TLS in this case, now it is off.

#### Key-Value Store Properties

These properties are used to configure the key-value store. The Open Source Edition only supports using the MapDB implementation.

```yaml
keyValue:
  type: "mapdb"
  mapdb:
    directory: "/var/lib/inetsoft/kv"
```

Property | Description | Required | Default Value
--- | --- | --- | ---
`type` | The type of key-value storage being used. This must be set to `mapdb` in the Open Source Edition. | Yes | None
`mapdb.directory` | The path to the directory in which the MapDB data files are stored. This *must* be mounted as a volume shared between all containers. The path is arbitrary, but it is recommended to use `/var/lib/inetsoft/kv`. | Yes | None

#### Blob Store Properties

These properties are used to configure the blob store. The Open Source Edition only supports the shared filesystem implementation.

```yaml
blob:
  type: "filesystem"
  cacheDirectory: "/var/lib/inetsoft/blob-cache"
  filesystem:
    directory: "/var/lib/inetsoft/blob"
```

Property | Description | Required | Default Value
--- | --- | --- | ---
`type` | The type of blob storage being used. This must be set to `filesystem` in the Open Source Edition. | Yes | None
`cacheDirectory` | The path to the local blob cache directory. It is arbitrary, but it is recommended to use `/var/lib/inetsoft/blob-cache`. This does not need to be mount and can be left in the container's ephemeral storage. | Yes | None
`filesystem.directory` | The path to the directory containing the blob data. This *must* be mounted as a volume shared between all containers. The path is arbitrary, but it is recommended to use `/var/lib/inetsoft/blob`. | Yes | None

#### External Storage Configuration

These properties are used to configure the external storage where backups and files created by scheduled tasks will be saved. The Open Source Edition only supports the shared filesystem implementation.

```yaml
externalStorage:
  type: "filesystem"
  filesystem:
    directory: "/var/lib/inetsoft/files"
```

Property | Description | Required | Default Value
--- | --- | --- | ---
`type` | The type of external storage being used. The Open Source Edition only supports the shard filesystem implementation. | Yes | None
`filesystem.directory` | The path to the directory where the files will be saved. This *must* be mounted as a volume shared between all containers. The path is arbitrary, but it is recommended to use `/var/lib/inetsoft/files`. | Yes | None

### Environment Variable Configuration

Any of the settings from the YAML configuration file may also be defined using environment variables. If a property is set in both an environment variable and the YAML file, the environment variable takes precedence.

The environment variables must be prefixed with `INETSOFTCONFIG_` with each property name in the path in upper case, separated by underscores. List properties should be specified as a single, comma-separated string.

For example, the following properties:

```yaml
pluginDirectory: "/var/lib/inetsoft/plugins"
cluster:
  tcpMembers:
    - "server:5701"
    - "scheduler:5701"
keyValue:
  mapdb:
    directory: "/var/lib/inetsoft/kv"
```

can be set with these environment variables:

| Name                                      | Value                        |
|-------------------------------------------|------------------------------|
| `INETSOFTCONFIG_PLUGINDIRECTORY`          | `/var/lib/inetsoft/plugins`  |
| `INETSOFTCONFIG_KEYVALUE_MAPDB_DIRECTORY` | `/var/lib/inetsoft/kv`       |
| `INETSOFTCONFIG_CLUSTER_TCPMEMBERS`       | `server:5701,scheduler:5701` |

### Application Properties

Application properties that are not required when the services are started are typically configured in the Enterprise Manager. The underlying properties can be seen and edited directly in the Enterprise manager as well.

Initial values for any of these properties can be set using environment variables on the storage container. The environment variables must be prefixed with `INETSOFTENV_`, be in all upper case, and the dots (.) replaced with underscores.

For example, the `mail.smtp.host` property can be set with the `INETSOFTENV_MAIL_SMTP_HOST` environment variable.

### Localize
Application provides localization files for each country, just copy the file from 
`srinter_{language}_{country}.properties`  
to   
`/usr/local/inetsoft/classes/inetsoft/util`  
then goto `EM/Setting/General/Localize` page to register the localization file.

## Docker Containers

There is one Docker image used for three containers. Each type of container uses a different command.

### Storage Initialization Container

This container is run once when you are starting the application for the first time. It sets up the underlying storage for use with the application.

The container must be started with a [configuration file](#yaml-configuration) mounted at `/var/lib/inetsoft/config/inetsoft.yaml` or have the equivalent configuration contained in [environment variables](#environment-variable-configuration). It should also have the `INETSOFT_MASTER_PASSWORD` environment variable set to some secret token shared with the other containers.

The storage container also sets the initial administrator password with the required `INETSOFT_ADMIN_PASSWORD` environment variable.

This container will set the initial value of application properties specified in the environment variables. See the [Application Properties](#application-properties) section for details.

For an example, see the `storage` service in the [example Docker Compose file](./docker-compose.yaml).

### Server Container

This container runs the main application server. It should only be started after the [storage initialization container](#storage-initialization-container) has finished running.

The container must be started with a [configuration file](#yaml-configuration) mounted at `/var/lib/inetsoft/config/inetsoft.yaml` or have the equivalent configuration contained in [environment variables](#environment-variable-configuration). It should also have the `INETSOFT_MASTER_PASSWORD` environment variable set to some secret token shared with the other containers.

For an example, see the `server` service in the [example Docker Compose file](./docker-compose.yaml).

### Scheduler Container

THis container runs the scheduler that handles the execution of scheduled tasks defined in the application server. It should only be started after the [storage initialization container](#storage-initialization-container) has finished running.

The container must be started with a [configuration file](#yaml-configuration) mounted at `/var/lib/inetsoft/config/inetsoft.yaml` or have the equivalent configuration contained in [environment variables](#environment-variable-configuration). It should also have the `INETSOFT_MASTER_PASSWORD` environment variable set to some secret token shared with the other containers.

For an example, see the `scheduler` service in the [example Docker Compose file](./docker-compose.yaml).
