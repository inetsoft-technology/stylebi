# Building the Docker Images

## Building the Base Image

You must create a Buildx builder instance. This is step is only required once:

```shell
docker buildx create --use --name multiplatform
```

The image tag is the version of the base Java image in the Dockerfile's `FROM` line (for
`eclipse-temurin:21.0.13_9-jdk-noble`, the tag is `21.0.13_9`). The Dockerfile upgrades all
installed OS packages, so rebuild and push the image periodically, even when the Java version
has not changed, to pick up OS security fixes. The tag in `docker/pom.xml` stays the same.

To build and push the image, run the following command:

```shell
docker buildx build \
  -t ghcr.io/inetsoft-technology/java:21.0.13_9 \
  --platform linux/amd64,linux/arm64 \
  --push \
  src/main/docker
```

The base image installs `fonts-noto-cjk` so Chinese/Japanese/Korean text renders in PDF and image
exports. After changing the Dockerfile, rebuild and push the base image under the same tag, then verify
with `src/test/docker/check-cjk-fonts.sh <image>`.

In order to push the image, you must have authenticated to `gchr.io` with the `docker login` command
using a Github user that has write permission on the inetsoft-technology repository. If you don't
have this permission, you can build the base image locally by replace the `--push` option with
`--load` in the command above.

## Building the StyleBI Image

From the StyleBI root directory, run the following command:

```shell
./mvnw clean package jib:dockerBuild -pl docker
```
