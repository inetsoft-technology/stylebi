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

An example configuration file can be found at [community-examples/inetsoft.yaml](./inetsoft.yaml) in this repository. This contains the configuration equivalent to the environment variables in the [sample Docker compose file](./docker-compose.yaml), except that it turns cluster TLS off, because it does not create a certificate authority. To use TLS, see [Cluster TLS](#cluster-tls).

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
`caCertificate` | The contents of the root CA certificate file. This may be used instead of the `caCertificateFile` property. | No | None
`singleNode` | Run a single node that listens only on the loopback address, so no TLS is needed. All services must run on the same host and share the installation. | No | `false`
`tlsDisabled` | Run a cluster without TLS. Nothing then authenticates the nodes that join, so any node that can reach the discovery port can join, and the thin-client port is unauthenticated too. A warning is logged on every start. TLS is off even if the CA settings are complete. | No | `false`

A cluster (`singleNode` is `false`) requires TLS. See [Cluster TLS](#cluster-tls).

Each server node also listens on the Ignite thin-client port (`10800` or the next free port up to `10900`). The other nodes of the cluster use it to detect a split cluster. This port should not be exposed. When the cluster uses TLS, a client of this port must present a certificate signed by the cluster CA. If `tlsDisabled` is `true` the port is unauthenticated: anyone who can reach it can read cluster data and node attributes. Nodes that only run scheduled cloud tasks (client mode) do not open it, and no node opens the Ignite binary REST port (`11211`).

Node attributes, which every node and thin client of the cluster can read, do not contain environment variables or Java system properties. They do contain the JVM arguments of the node, and this cannot be turned off. Do not put passwords or other secrets in JVM arguments, whether they are passed with `-D`, `JAVA_OPTS`, `JAVA_TOOL_OPTIONS`, the `schedule.java.opts` property or `-DinetsoftConfig.*` overrides.

#### Cluster TLS

The nodes of a cluster authenticate each other and encrypt their connections with TLS. All nodes use the same certificate authority (CA). This has nothing to do with the HTTPS certificate of the web application.

##### Default Behavior

A node that is not in single node mode (`singleNode` is `false`, the default) does not start without a CA, unless [TLS is turned off](#turning-tls-off). The CA certificate, its private key and the password of the key must be supplied to the storage, server, and scheduler containers. A node also does not start if they cannot be used. The error message names the reason, for example a wrong password, a private key that is not encrypted or not an RSA key, a certificate without a common name (CN), or an expired certificate.

Each node signs its own certificate with the CA and keeps it in `node.jks` and `trust.jks` in its home directory. On every start, a node replaces these files if the certificate has expired, if the files are damaged, or if they do not belong to the configured CA and password, so they never have to be deleted by hand. Certificates of further CAs that you add to `trust.jks` are kept as long as the file also holds the configured CA certificate; their subjects are logged on every start.

The [example Docker Compose file](./docker-compose.yaml) creates a CA and uses TLS, if the StyleBI image is version 2.1 or later. With an older image, its cluster runs without TLS. The templates for AWS, Azure and Google create a CA and use TLS. They need an image of version 2.1 or later. The StyleBI Kubernetes operator creates a CA and uses TLS, unless the resource turns it off. The example resources for the operator do not turn it off.

##### Creating a CA

The StyleBI images of version 2.1 or later contain a script that creates a CA:

```
/usr/local/inetsoft/bin/create-cluster-ca.sh <output-dir> [--days <days>] [--subject <dn>]
```

Option | Description | Default Value
--- | --- | ---
`--days` | The number of days that the certificate is valid, from 1 to 99999. | `3650`
`--subject` | The subject of the certificate. It must contain a CN. | `CN=StyleBI Cluster CA, O=StyleBI`

It writes three files:

File | Content | Property | Environment Variable
--- | --- | --- | ---
`cluster-ca.crt` | The certificate | `caCertificateFile` | `INETSOFTCONFIG_CLUSTER_CACERTIFICATEFILE`
`cluster-ca.key` | The encrypted private key | `caKeyFile` | `INETSOFTCONFIG_CLUSTER_CAKEYFILE`
`cluster-ca.password` | The generated password of the private key | `caKeyPasswordFile` | `INETSOFTCONFIG_CLUSTER_CAKEYPASSWORDFILE`

The script never changes an existing CA, so it can run before every start:

Exit code | Meaning
--- | ---
`0` | The CA was created, or all three files exist and were kept.
`1` | Nothing was created. Either only some of the files exist (the message names the missing ones), or an error occurred.
`2` | An option is wrong, or the subject has no CN.

To run it without Docker Compose, use an empty directory that the user ID 1000 can write to:

```
docker run --rm -v "$PWD/cluster-ca:/ca" --entrypoint /usr/local/inetsoft/bin/create-cluster-ca.sh <image> /ca
```

The `cluster_ca` service of the example Docker Compose file runs the script and stores the files in the `inetsoft_ca` volume, which the storage, server, and scheduler containers mount at `/var/lib/inetsoft/cluster-ca`. The shared configuration refers to them with these variables:

```yaml
INETSOFTCONFIG_CLUSTER_CACERTIFICATEFILE: "/var/lib/inetsoft/cluster-ca/cluster-ca.crt"
INETSOFTCONFIG_CLUSTER_CAKEYFILE: "/var/lib/inetsoft/cluster-ca/cluster-ca.key"
INETSOFTCONFIG_CLUSTER_CAKEYPASSWORDFILE: "/var/lib/inetsoft/cluster-ca/cluster-ca.password"
```

To turn on TLS in an existing deployment, add the service and the variables to its compose file, remove `INETSOFTCONFIG_CLUSTER_TLSDISABLED` from it and from your own override files, and then run `docker compose pull`, `docker compose down` and `docker compose up -d`. `up` alone does not update an image that you already have.

##### Using Your Own CA

Requirements:

- The certificate and the private key are PEM encoded.
- The private key is an RSA key, it belongs to the certificate, and it is encrypted with a password.
- The subject of the certificate has a common name (CN).
- The certificate is valid now. Node certificates end with it, so choose a long validity.
- The certificate should be marked as a CA (basic constraints `CA:TRUE`). A certificate without it works, but every node logs a warning when it starts.
- In FIPS mode, the password must have at least 14 characters, and the key must be a PKCS#8 key that is encrypted with PBES2, AES-256-CBC and PBKDF2 with HMAC-SHA-256 and a salt of at least 16 bytes. Some versions of OpenSSL write a salt of only 8 bytes by default, which FIPS mode rejects. The script above creates a key that meets these requirements.

Use a CA only for one StyleBI cluster. Every certificate that the CA has signed gives access to the cluster.

**No line break at the end of the password.** A password in `caKeyPassword` (`INETSOFTCONFIG_CLUSTER_CAKEYPASSWORD`) is used as it is. A line break at its end is a part of the password, and the node does not start because the password is wrong. This happens easily if you store the password in a Kubernetes secret, Azure Key Vault, AWS Secrets Manager or Google Secret Manager from a file, because `echo` and most editors add a line break. Create the file like this:

```
IFS= read -rs CA_PASSWORD && (umask 077; printf '%s' "$CA_PASSWORD" > ca.password); unset CA_PASSWORD
```

The command waits until you have typed the password and pressed Enter. It does not show the password, and the password does not get into the history of the shell. It needs Bash, for example Git Bash on Windows.

A password in a file that `caKeyPasswordFile` (`INETSOFTCONFIG_CLUSTER_CAKEYPASSWORDFILE`) refers to is not affected: line breaks at the end of the file are ignored.

If your private key is not encrypted yet, encrypt it with this password:

```
openssl pkcs8 -topk8 -v2 aes-256-cbc -v2prf hmacWithSHA256 -in plain.key -out ca.key -passout file:ca.password
```

When the CA is stored in the secret or the volume, delete `ca.password` and the unencrypted key `plain.key` from your disk. If you keep a backup, store the encrypted key `ca.key` and its password in different, protected places.

The files must be readable by the user ID 1000, the user of the StyleBI images, and should not be readable by anybody else.

##### Cluster TLS in the Example Docker Compose File

TLS is on by default. There is nothing to do.

###### How the CA is created and used

1. The `cluster_ca` service runs before the other StyleBI containers. It uses the StyleBI image and runs the script `/usr/local/inetsoft/bin/create-cluster-ca.sh`. The script creates the CA certificate, an encrypted RSA key and a random password, or keeps the files if they exist.
2. The files `cluster-ca.crt`, `cluster-ca.key` and `cluster-ca.password` are in the volume `inetsoft_ca`. The storage, server and scheduler containers mount it read-only at `/var/lib/inetsoft/cluster-ca`.
3. The variables `INETSOFTCONFIG_CLUSTER_CACERTIFICATEFILE`, `INETSOFTCONFIG_CLUSTER_CAKEYFILE` and `INETSOFTCONFIG_CLUSTER_CAKEYPASSWORDFILE` in the shared configuration at the top of `docker-compose.yaml` refer to the files. Each node signs its own certificate with the CA when it starts.

`docker compose down` keeps the volume. `docker compose down -v` deletes it together with all data, and the next start creates a new CA.

To check it, open "Monitoring" > "Summary" in Enterprise Manager: the row "Cluster TLS" shows the state. If TLS is off, this page and the page "Cluster" show a warning.

###### Using your own CA

1. Put your files in a directory `my-ca` next to `docker-compose.yaml`, with the names `cluster-ca.crt` (certificate), `cluster-ca.key` (encrypted private key) and `cluster-ca.password` (password of the key). See the requirements above.
2. Stop the containers if they run. Do not add `-v`, which deletes the data:

   ```shell
   docker compose down
   ```

3. Copy the files to the volume. The command uses the `storage_perms` service, which has the volume. It replaces the files of a CA that is already there, and makes the user ID 1000 the owner:

   ```shell
   docker compose run --rm --no-deps -v "$PWD/my-ca:/my-ca:ro" storage_perms sh -c "cp /my-ca/cluster-ca.* /tmp/inetsoft_ca/ && chown 1000:1000 /tmp/inetsoft_ca/cluster-ca.* && chmod 600 /tmp/inetsoft_ca/cluster-ca.*"
   ```

   Delete the directory `my-ca` afterwards. If you keep a backup, store the key and its password in different, protected places.

4. Start the containers. The `cluster_ca` service finds the three files and keeps them:

   ```shell
   docker compose up -d
   ```

###### Turning TLS off and on

To turn TLS off, add this line to the shared configuration at the top of `docker-compose.yaml`. The CA settings can stay, they are ignored:

```yaml
INETSOFTCONFIG_CLUSTER_TLSDISABLED: "true"
```

To turn TLS on again, remove the line. In both cases all containers must be stopped, because nodes with and without TLS cannot run in one cluster:

```shell
docker compose down
docker compose up -d
```

Without TLS, nothing authenticates a node that joins the cluster. Do not expose the cluster ports then.

##### Backup and Expiry

Back up all three files, but store the password in a different, protected place than the private key: who has both can join the cluster. The CA does not encrypt stored data, so nothing is lost with it. With the Kubernetes operator or a cloud template, back up the secret that holds the CA. This backup has both the key and the password, so protect it like a password. If the CA is lost, create a new one and [replace the CA](#replacing-the-ca).

After the CA certificate has expired, nodes do not start and cannot connect to each other any more, and scheduled cloud tasks fail. There is no warning when a node starts shortly before that date, so note the date and replace the CA in time. This command shows it:

```
keytool -printcert -file cluster-ca.crt
```

##### Replacing the CA

How to do this depends on the private key.

- A CA certificate that is renewed with the **same key and the same subject** can be rolled out: replace the certificate on one node after the other and restart it. Restarted nodes and nodes that still use the old certificate accept each other until the old certificate expires. The script cannot renew a certificate, it always creates a new key.
- A CA with a **new key** needs all nodes to be stopped, including the scheduler, before the CA files or settings are replaced. A node reads them on every start and makes its certificate again, so a node or scheduler that restarts with the new CA while others still run with the old one cannot join them. To create the new CA with the script, move the three old files to another place first.

With the Kubernetes operator, store the new CA in a secret with a new name and refer to it. The operator then stops all servers and starts them again, also if the key is the same. To replace a CA that the operator created, delete its secret `<name>-cluster-ca` in a maintenance window. For AWS, Azure and Google, follow the README of the platform.

##### Turning TLS Off

Set `tlsDisabled` to `true` (environment variable `INETSOFTCONFIG_CLUSTER_TLSDISABLED`) on all nodes. TLS is then off even if the CA settings are complete, and every node logs a warning when it starts.

**Risk:** nothing authenticates the nodes that join. Anyone who can reach the discovery port (`5701`) can join the cluster, and anyone who can reach the thin-client port (`10800` and up) can read cluster data and node attributes. Connections between the nodes are not encrypted. Only do this in a network that you trust, and never expose these ports.

A single node does not need TLS: set `singleNode` to `true` instead.

##### Upgrading an Existing Cluster

An existing installation with more than one node, or with a default `inetsoft.yaml` (which is cluster mode), and no CA settings no longer starts. For the upgrade, configure the CA settings, set `singleNode` to `true` for a single node, or set `tlsDisabled` to `true`.

`tlsDisabled` and `caKeyPasswordFile` are new in version 2.1. Version 2.0 ignores their environment variables, but does not start if they are in `inetsoft.yaml`. So change `inetsoft.yaml` only when the node is stopped for the upgrade.

**Nodes with TLS and nodes without it cannot join the same cluster, so there is no rolling update when TLS is turned on or off.** StyleBI is not available during the change:

1. Let running scheduled tasks finish, then stop all nodes, including the scheduler. A cloud runner that was started before the change cannot join the cluster afterwards. Do not delete the storage.
2. Change the settings on all nodes, and upgrade them if you do both together.
3. Start the nodes again.

This includes an upgrade of a cluster that has complete CA settings if you set `tlsDisabled` to `true`: version 2.0 ignores the variable and uses TLS, version 2.1 turns TLS off.

**A cluster that already uses TLS must be stopped completely for the upgrade from version 2.0 to 2.1**, also if you keep TLS on. Nodes of the two versions cannot send files to each other in a cluster with TLS, for example for a backup of the storage.

With the Kubernetes operator, the steps depend on whether the servers already use TLS. If they do, which with version 2.0 is only possible if at least `INETSOFTCONFIG_CLUSTER_CAKEYPASSWORD` is set in `serverEnvironment`, keep the CA settings and do not follow the steps below. See the section "Upgrading to a version with cluster TLS" in `integration/stylebi-operator/src/main/helm/stylebi-operator/README.md` of the StyleBI Enterprise repository.

If the servers do not use TLS yet, keep TLS off until everything is upgraded:

1. In each StyleBI resource, add `INETSOFTCONFIG_CLUSTER_TLSDISABLED` with the literal value `"true"` (not `valueFrom`) to `serverEnvironment`, and remove all CA settings: `caKey*` and `caCertificate*` in `cluster`, and `INETSOFTCONFIG_CLUSTER_CA*` in `serverEnvironment`. An image older than 2.1 ignores the variable and would use TLS with them.
2. Upgrade the chart and the operator together. If you installed the chart with `serviceAccount.create=false`, first allow your service account to `create` `secrets`.
3. Upgrade the StyleBI image in the resource, and the image of the cloud runner to the same release.
4. Remove `INETSOFTCONFIG_CLUSTER_TLSDISABLED`, and add your own CA if you want to use one. The operator then stops all servers and starts them with TLS.

If you change a resource back to the old image, plugins that were already upgraded keep the new version.

An upgraded operator turns TLS on for every resource without this variable. Do not turn TLS on while the StyleBI image is older than 2.1, because its scheduled tasks cannot join the cluster.

##### Scheduled Tasks in a Cloud Runner

This applies to StyleBI Enterprise with a cloud runner, which runs every scheduled task in its own container. The container does not get the CA private key or its password. The server issues it a certificate that expires one hour after the task timeout (`schedule.task.timeout`), or with the CA if that is earlier.

When the cluster uses TLS, the image of the cloud runner must be of the same release as the server. The table lists what else is needed. The README files are in the StyleBI Enterprise repository.

Platform | Required with TLS | Who can read the credential of a task | README
--- | --- | --- | ---
Docker | A custom image must run as the user ID 1000 | Whoever has access to the Docker daemon | `integration/inetsoft-integration-docker/README.md`
Kubernetes | The server can `create` `secrets` in its namespace. The operator grants this | Whoever can read secrets or create pods or jobs in the namespace | `integration/stylebi-operator/src/main/helm/stylebi-operator/README.md`
AWS Fargate | `INETSOFT_MASTER_PASSWORD` is set on the server, and the task definition of the runner has the same value | Whoever can read the details of the ECS task and knows the master password | `integration/cloud/aws/README.md`
Azure | `Microsoft.App/jobs/delete` | Whoever has `Microsoft.App/jobs/listSecrets/action` | `integration/cloud/azure/README.md`
Google Cloud | `secretmanager.secrets.create`, `secretmanager.versions.add`, `secretmanager.versions.access` and `secretmanager.secrets.delete` | Whoever has `secretmanager.versions.access` | `integration/cloud/google/README.md`

##### Known Limits

- Someone who can read the credential of a task can join the cluster until it expires. Limit the rights in the table above.
- AWS: if you do not configure a task definition, StyleBI registers one that contains the master password in plain text. Use your own task definition, which gets it from a secret.
- Azure: do not set `AZURE_HTTP_LOG_DETAIL_LEVEL` to a value that logs the body of requests, because they contain the credential.
- The health port (`8081`) answers without a login and shows whether the cluster uses TLS. Keep it private.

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
