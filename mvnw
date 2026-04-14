#!/bin/sh
# ----------------------------------------------------------------------------
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#    http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
# ----------------------------------------------------------------------------

# ----------------------------------------------------------------------------
# Apache Maven Wrapper startup batch script, version 3.3.2
#
# Optional ENV vars:
# ------------------
#   JAVA_HOME - location of a JDK home dir
#   MAVEN_OPTS - parameters passed to the Java VM when running Maven
#     e.g. to debug your own Maven build:
#       set MAVEN_OPTS=-Xdebug -Xrunjdwp:transport=dt_socket,server=y,suspend=y,address=8000
#   MAVEN_SKIP_RC - flag to disable loading of ~/.mavenrc
# ----------------------------------------------------------------------------

if [ -z "$MAVEN_SKIP_RC" ]; then
  if [ -f /usr/local/etc/mavenrc ]; then
    . /usr/local/etc/mavenrc
  fi
  if [ -f /etc/mavenrc ]; then
    . /etc/mavenrc
  fi
  if [ -f "$HOME/.mavenrc" ]; then
    . "$HOME/.mavenrc"
  fi
fi

# OS specific support.  $var _must_ be set to either true or false.
cygwin=false
darwin=false
mingw=false
case "$(uname)" in
  CYGWIN*)
    cygwin=true
    ;;
  MINGW*)
    mingw=true
    ;;
  Darwin*)
    darwin=true
    ;;
esac

# Attempt to set APP_HOME
# Resolve links: $0 may be a link
PRG="$0"
# Need this for relative symlinks.
while [ -h "$PRG" ]; do
  ls=$(ls -ld "$PRG")
  link=$(expr "$ls" : '.*-> \(.*\)$')
  if expr "$link" : '/.*' > /dev/null; then
    PRG="$link"
  else
    PRG="$(dirname "$PRG")/$link"
  fi
done
SAVED="$(pwd)"
cd "$(dirname "$PRG")" > /dev/null || exit 1
APP_HOME="$(pwd -P)"
cd "$SAVED" > /dev/null || exit 1

APP_NAME="mvnw"
APP_BASE_NAME="$(basename "$0")"

# Add default JVM options here. You can also use JAVA_OPTS and MAVEN_OPTS to pass JVM options to this script.
DEFAULT_JVM_OPTS="-Xmx256m -Xms256m"

# Find the project basedir, i.e. the directory that contains the folder ".mvn".
# Fallback to current directory if not found.
MAVEN_PROJECTBASEDIR="${MAVEN_BASEDIR:-}"
if [ -z "$MAVEN_PROJECTBASEDIR" ]; then
  find_maven_basedir() {
    local basedir
    basedir="$(cd "$(dirname "$0")" && pwd)"
    wdir=$basedir
    while [ "$wdir" != '/' ]; do
      if [ -d "$wdir/.mvn" ]; then
        basedir=$wdir
        break
      fi
      wdir="$(cd "$wdir/.." && pwd)"
    done
    echo "${basedir}"
  }
  MAVEN_PROJECTBASEDIR=$(find_maven_basedir)
fi

WRAPPER_PROPERTIES="$MAVEN_PROJECTBASEDIR/.mvn/wrapper/maven-wrapper.properties"

if [ -r "$WRAPPER_PROPERTIES" ]; then
  . "$WRAPPER_PROPERTIES"
fi

MAVEN_WRAPPER_JAR="$MAVEN_PROJECTBASEDIR/.mvn/wrapper/maven-wrapper.jar"

if [ ! -f "$MAVEN_WRAPPER_JAR" ]; then
  DOWNLOAD_URL="${wrapperUrl:-}"
  if [ -z "$DOWNLOAD_URL" ]; then
    # Try reading from the properties file
    DOWNLOAD_URL=$(grep -e 'wrapperUrl' "$WRAPPER_PROPERTIES" | sed -e 's/.*=//')
  fi
  if [ -n "$DOWNLOAD_URL" ]; then
    echo "Downloading $DOWNLOAD_URL"
    if command -v wget > /dev/null 2>&1; then
      wget -q -O "$MAVEN_WRAPPER_JAR" "$DOWNLOAD_URL" || exit 1
    elif command -v curl > /dev/null 2>&1; then
      curl -sL -o "$MAVEN_WRAPPER_JAR" "$DOWNLOAD_URL" || exit 1
    else
      echo "ERROR: Neither wget nor curl is available. Cannot download Maven Wrapper JAR." >&2
      exit 1
    fi
  fi
fi

DISTRIBUTION_URL=$(grep -e 'distributionUrl' "$WRAPPER_PROPERTIES" | sed -e 's/.*=//')

MAVEN_HOME_PARENT="${HOME}/.m2/wrapper/dists"
DISTRIBUTION_ID=$(echo "$DISTRIBUTION_URL" | sed -e 's|.*/||' -e 's/\.zip//')
MAVEN_HOME="${MAVEN_HOME_PARENT}/${DISTRIBUTION_ID}/${DISTRIBUTION_ID}"

if [ ! -d "$MAVEN_HOME" ]; then
  echo "Downloading: $DISTRIBUTION_URL"
  mkdir -p "${MAVEN_HOME_PARENT}/${DISTRIBUTION_ID}"
  MAVEN_ZIP="${MAVEN_HOME_PARENT}/${DISTRIBUTION_ID}/${DISTRIBUTION_ID}.zip"
  if command -v wget > /dev/null 2>&1; then
    wget -q -O "$MAVEN_ZIP" "$DISTRIBUTION_URL" || exit 1
  elif command -v curl > /dev/null 2>&1; then
    curl -sL -o "$MAVEN_ZIP" "$DISTRIBUTION_URL" || exit 1
  else
    echo "ERROR: Neither wget nor curl is available. Cannot download Maven distribution." >&2
    exit 1
  fi
  unzip -qo "$MAVEN_ZIP" -d "${MAVEN_HOME_PARENT}/${DISTRIBUTION_ID}" || exit 1
  rm -f "$MAVEN_ZIP"
  echo "Maven distribution unpacked at: $MAVEN_HOME"
fi

JAVA_CMD="${JAVA_HOME:-}/bin/java"
if [ -z "$JAVA_HOME" ]; then
  JAVA_CMD="java"
fi

exec "$JAVA_CMD" \
  $DEFAULT_JVM_OPTS \
  $JAVA_OPTS \
  $MAVEN_OPTS \
  -classpath "$MAVEN_WRAPPER_JAR" \
  "-Dmaven.home=${MAVEN_HOME}" \
  "-Dmaven.multiModuleProjectDirectory=${MAVEN_PROJECTBASEDIR}" \
  org.apache.maven.wrapper.MavenWrapperMain "$@"
