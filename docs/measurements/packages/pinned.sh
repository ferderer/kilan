#!/bin/sh
# What Maven does with a stated version after the package that made it necessary has moved on.
# Needs Maven and the network. Usage: pinned.sh <empty directory>
mkdir -p "$1" && cd "$1" || exit 1
jackson='<dependency><groupId>com.fasterxml.jackson.core</groupId><artifactId>jackson-databind</artifactId><version>2.15.3</version></dependency>'
show() {
    cat > pom.xml <<P
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>example</artifactId><version>1</version>
  <dependencyManagement><dependencies>$2</dependencies></dependencyManagement>
  <dependencies><dependency><groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-json</artifactId><version>$1</version></dependency></dependencies>
</project>
P
    mvn -q -B dependency:tree -DoutputFile="$PWD/tree.txt"
    echo "Spring Boot $1, jackson-databind ${2:+2.15.3 }${2:-not }stated: $(grep -o 'databind:jar:[0-9.]*' tree.txt), warnings: $(mvn -B validate 2> /dev/null | grep -c WARN)" | sed 's/<dependency>.*<\/dependency>//'
}
show 3.1.0 ''
show 3.1.0 "$jackson"
show 3.3.0 ''
show 3.3.0 "$jackson"
