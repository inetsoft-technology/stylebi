#
# inetsoft-docker-community - StyleBI is a business intelligence web application.
# Copyright © 2024 InetSoft Technology (info@inetsoft.com)
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program. If not, see <http://www.gnu.org/licenses/>.
#

# The JDK install below is adapted from the Eclipse Temurin image
# (https://github.com/adoptium/containers/tree/main/21/jdk/ubuntu/noble), limited to amd64 and
# arm64. Installing the JDK here, instead of using the eclipse-temurin image, lets the image pick
# up a JDK release as soon as Adoptium publishes its binaries, and keeps the OS independent of the
# JDK vendor. Its entrypoint script (USE_SYSTEM_CA_CERTS) is left out because Jib sets the
# StyleBI image's entrypoint. It must be a JDK, not a JRE, because
# create-cluster-ca.sh starts a Java source file.
FROM ubuntu:noble-20261120.1

ENV JAVA_HOME=/opt/java/openjdk
ENV PATH=$JAVA_HOME/bin:$PATH

# Default to UTF-8 file.encoding
ENV LANG='en_US.UTF-8' LANGUAGE='en_US:en' LC_ALL='en_US.UTF-8'

# Same packages as the eclipse-temurin image, so the image contents stay the same as before
RUN set -eux; \
    apt-get update; \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        curl \
        wget \
        gnupg \
        fontconfig \
        ca-certificates p11-kit \
        binutils \
        tzdata \
        locales \
    ; \
    echo "en_US.UTF-8 UTF-8" >> /etc/locale.gen; \
    locale-gen en_US.UTF-8; \
    rm -rf /var/lib/apt/lists/*

# To update the JDK, change JAVA_VERSION, both checksums and both URLs. The checksums are in the
# .sha256.txt files next to the binaries on the Adoptium release page.
ENV JAVA_VERSION=jdk-21.0.13.1+2

RUN set -eux; \
    ARCH="$(dpkg --print-architecture)"; \
    case "${ARCH}" in \
       amd64) \
         ESUM='bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e'; \
         BINARY_URL='https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz'; \
         ;; \
       arm64) \
         ESUM='8c72816a6b308842d5ed1f13e5826b69c567da4784f7238d7e800efa71fe54b1'; \
         BINARY_URL='https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_aarch64_linux_hotspot_21.0.13.1_2.tar.gz'; \
         ;; \
       *) \
         echo "Unsupported arch: ${ARCH}"; \
         exit 1; \
         ;; \
    esac; \
    wget --progress=dot:giga -O /tmp/openjdk.tar.gz ${BINARY_URL}; \
    wget --progress=dot:giga -O /tmp/openjdk.tar.gz.sig ${BINARY_URL}.sig; \
    export GNUPGHOME="$(mktemp -d)"; \
    # Adoptium GPG Key (DEB/RPM Signing Key) <temurin-dev@eclipse.org>
    gpg --batch --keyserver keyserver.ubuntu.com --recv-keys 3B04D753C9050D9A5D343F39843C48A565F8F04B; \
    gpg --batch --verify /tmp/openjdk.tar.gz.sig /tmp/openjdk.tar.gz; \
    rm -rf "${GNUPGHOME}" /tmp/openjdk.tar.gz.sig; \
    echo "${ESUM} */tmp/openjdk.tar.gz" | sha256sum -c -; \
    mkdir -p "$JAVA_HOME"; \
    tar --extract \
        --file /tmp/openjdk.tar.gz \
        --directory "$JAVA_HOME" \
        --strip-components 1 \
        --no-same-owner \
    ; \
    rm -f /tmp/openjdk.tar.gz ${JAVA_HOME}/lib/src.zip; \
    find "$JAVA_HOME/lib" -name '*.so' -exec dirname '{}' ';' | sort -u > /etc/ld.so.conf.d/docker-openjdk.conf; \
    ldconfig; \
    java -Xshare:dump; \
    fileEncoding="$(echo 'System.out.println(System.getProperty("file.encoding"))' | jshell -s -)"; \
    [ "$fileEncoding" = 'UTF-8' ]; \
    rm -rf ~/.java; \
    java --version

ENV JAVA_MEMORY_OPTS='-XX:MaxRAMPercentage=75.0'
# DisableExplicitGC keeps System.gc() in plugins/third-party code (and RMI DGC, about once per
# idle hour) from causing STW full GCs. XSwapper uses DiagnosticCommand gcRun (#77579), which it
# doesn't block. The JDK's System.gc() fallback before a direct-buffer OOME is lost, but with the
# deployed -Xms == -Xmx at 65-75% of container RAM the container is OOM-killed first.
# Jib overrides this value in docker/pom.xml; keep the two in sync.
ENV JAVA_GC_OPTS='-XX:+AlwaysPreTouch -XX:+UseG1GC -XX:+DisableExplicitGC'
ENV JAVA_LOCALE_OPTS='-Duser.language=en -Duser.country=US -Djava.locale.providers=COMPAT,SPI'
ENV JAVA_CODECACHE_OPTS='-XX:InitialCodeCacheSize=100M -XX:ReservedCodeCacheSize=200m -XX:+UseCodeCacheFlushing'
ENV JAVA_NETWORK_OPTS='-Djava.net.preferIPv4Stack=true'
ENV JAVA_DEBUG_OPTS=''
ENV JAVA_OPTS='-server $JAVA_MEMORY_OPTS $JAVA_GC_OPTS $JAVA_CODECACHE_OPTS $JAVA_LOCALE_OPTS $JAVA_NETWORK_OPTS $JAVA_DEBUG_OPTS -Djava.io.tmpdir=/var/lib/inetsoft/temp -Dinetsoft.log.dir=/var/lib/inetsoft/logs -Dinetsoft.metadata.dir=/var/lib/inetsoft/metadata'
ENV JAVA_CLASSPATH=''

# fonts-noto-cjk supplies Han/Kana/Hangul glyphs; without it server-side rendering (PDF/image export,
# chart text) draws Chinese/Japanese/Korean text as empty boxes (#82840). fonts-symbola is an outline
# font for emoji and symbols (the bitmap-only fonts-noto-color-emoji cannot be drawn into a PDF); the
# JDK's Dialog font picks both up as fallback fonts (#84195). fonts-symbola stops at Unicode 9; newer
# emoji come from the Noto Emoji font that docker/pom.xml adds to the StyleBI image (#84984).
RUN apt-get update \
  && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends fonts-dejavu \
  fonts-liberation2 fonts-croscore fonts-freefont-ttf fonts-roboto fonts-noto-cjk fonts-symbola \
  gettext-base fontconfig \
  && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
  && rm -rf /var/cache/apt/* \
  && rm -rf /var/lib/apt/lists/* \
  && userdel -rf ubuntu \
  && groupadd -g 1000 inetsoft \
  && useradd -u 1000 -g 1000 -d /var/lib/inetsoft -s /bin/bash -m inetsoft \
  && mkdir -p /usr/local/inetsoft/classes \
  && chown -R inetsoft:inetsoft /usr/local/inetsoft \
  && mkdir -p /var/lib/inetsoft/config \
  && mkdir -p /var/lib/inetsoft/temp \
  && chown -R inetsoft:inetsoft /var/lib/inetsoft \
  && fc-cache

EXPOSE 1099
EXPOSE 5701
EXPOSE 8080
EXPOSE 8081

WORKDIR /var/lib/inetsoft
USER inetsoft
