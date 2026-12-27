# Building the Docker Images

## Building the Base Image

You must create a Buildx builder instance. This is step is only required once:

```shell
docker buildx create --use --name multiplatform
```

The base image is `ubuntu` (pinned to a dated `noble` tag in the Dockerfile's `FROM` line) with
the Eclipse Temurin JDK installed from the binaries Adoptium publishes. The image tag is the JDK
version in the Dockerfile's `JAVA_VERSION` (for `jdk-21.0.13.1+2`, the tag is `21.0.13.1_2`). A
rebuild for the same JDK version adds a `-b<N>` suffix, counting from `-b2` for the second build
(`21.0.13.1_2-b2`, `21.0.13.1_2-b3`, ...). The first build for a new JDK version has no suffix.
Never push over an existing tag: a build that already pulled it would keep using the old image,
and the old tag is what a rollback goes back to.

To update the JDK, change `JAVA_VERSION` and the checksum and download URL for each architecture
in the Dockerfile. The checksums are in the `.sha256.txt` files next to each binary on the
release page of the [temurin21-binaries](https://github.com/adoptium/temurin21-binaries/releases)
repository. Then build and push the image with the new tag, and change the tag in `docker/pom.xml`.
To roll back, change the tag in `docker/pom.xml` back to the previous one.

The Dockerfile upgrades all installed OS packages, so rebuild and push the image periodically, even
when the JDK version has not changed, to pick up OS security fixes. Push each rebuild under the
next `-b<N>` tag and change the tag in `docker/pom.xml` to it. Update the dated `ubuntu` tag in the
`FROM` line from time to time as well.

Always build with `--no-cache --pull`. A cached `apt-get upgrade` layer would republish stale OS
packages, so rebuild and push the image whenever the scan reports an OS package finding.

To build and push the image, run the following command, where `<tag>` is the new tag (the one
you put in `docker/pom.xml`):

```shell
docker buildx build \
  --no-cache --pull \
  -t ghcr.io/inetsoft-technology/java:<tag> \
  --platform linux/amd64,linux/arm64 \
  --push \
  src/main/docker
```

The base image installs `fonts-noto-cjk` so Chinese/Japanese/Korean text renders in PDF and image
exports, and `fonts-symbola` (an outline font) so emoji and symbols up to Unicode 9 do. The JDK's
Dialog font falls back to both, and `fonts-symbola` therefore also joins that fallback for chart and
image text. A StyleBI image built on an older base image keeps drawing these characters as boxes:
after changing the Dockerfile, rebuild and push the base image under a new tag, change the tag in
`docker/pom.xml`, rebuild the StyleBI image on it, then verify with
`src/test/docker/check-cjk-fonts.sh <image>` (or `--container <name>` for a running container),
which runs `fc-list` and fails if no outline font covers Han or emoji. Run it on a StyleBI image,
not on the base image: the newer emoji come from a font only the StyleBI image has (see [Bundled
Emoji Font](#bundled-emoji-font)).

In order to push the image, you must have authenticated to `ghcr.io` with the `docker login` command
using a Github user that has write permission on the inetsoft-technology repository. If you don't
have this permission, you can build the base image locally by replace the `--push` option with
`--load` in the command above.

## Building the StyleBI Image

From the StyleBI root directory, run the following command:

```shell
./mvnw clean package jib:dockerBuild -pl docker
```

### Bundled Emoji Font

Ubuntu has no outline font package for emoji newer than Unicode 9, so `src/main/docker/fonts` holds the
monochrome Noto Emoji font, and Jib copies that directory to `/usr/local/share/fonts` in the StyleBI
image. The enterprise image is built on the community image and inherits it. The JDK's Dialog font prefers
it to `fonts-symbola` for the emoji both have.

`noto-emoji/NotoEmoji-wght.ttf` is an unmodified copy of `ofl/notoemoji/NotoEmoji[wght].ttf` (version
3.002) from [google/fonts](https://github.com/google/fonts) at commit
`b979dba422e445492b0eb9951ac52ee0b4d648c3`, SHA-256
`de6c18832938afc99caf132b39d6a30a19bac7f2e812e28db2535b4608d27551`. It is licensed under the SIL Open
Font License 1.1; keep `OFL.txt` next to it. It has no glyphs for the emoji added in Unicode 16 and 17
(for example U+1FAE9), which are still drawn as empty boxes. To update it, replace the file and the
commit, version and checksum here.
