#!/bin/sh
# Runs the adapters for JDBC (with H2) and for Kafka (with a broker on this computer). Needs JDK 21, Maven, python3 and the network.
# Usage: libraries.sh <empty directory>
set -e
here=$(cd "$(dirname "$0")" && pwd)
repository=$(cd "$here/../../.." && pwd)
mkdir -p "$1" && cd "$1" && work=$PWD
cp -r "$here/sql" "$here/kafka" "$here"/*.java . && mkdir kilan && cp -r "$repository/src" "$repository/pom.xml" kilan
(cd kilan && patch -s -p1 < "$here/prototype.patch" && mvn -q -B -DskipTests package)
kilan() { java -jar "$work/kilan/target/kilan.jar" "$@" 2>&1 | grep -v 'Picked up\|SLF4J' || true; }
load() {
    mkdir -p "$1" && cat > pom.xml <<P
<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><groupId>x</groupId><artifactId>x</artifactId><version>1</version>
<dependencies><dependency><groupId>$2</groupId><artifactId>$3</artifactId><version>$4</version></dependency></dependencies></project>
P
    mvn -q -B dependency:copy-dependencies -DoutputDirectory="$work/$1" -DincludeScope=runtime
}
load sql/sql/libraries com.h2database h2 2.3.232
load kafka/kafka/libraries org.apache.kafka kafka-clients 3.9.0
load broker org.apache.kafka kafka_2.13 3.9.0

echo "== H2"; kilan run sql
cat > server.properties <<P
process.roles=broker,controller
node.id=1
controller.quorum.voters=1@localhost:9093
listeners=PLAINTEXT://localhost:9092,CONTROLLER://localhost:9093
advertised.listeners=PLAINTEXT://localhost:9092
controller.listener.names=CONTROLLER
log.dirs=$work/data
offsets.topic.replication.factor=1
group.initial.rebalance.delay.ms=0
P
java -cp "broker/*" kafka.tools.StorageTool format -t MkU3OEVBNTcwNTJENDM2Qg -c server.properties > /dev/null 2>&1
java -cp "broker/*" kafka.Kafka server.properties > broker.log 2>&1 & broker=$!
trap 'kill $broker' EXIT
until python3 -c 'import socket; socket.create_connection(("localhost", 9092), 1)' 2> /dev/null; do sleep 1; done
echo "== Kafka"; kilan run kafka
libraries="kafka/kafka/libraries/*"
java -cp "$libraries" Committed.java group-1 topic-1 2>&1 | grep committed
echo "== What the interfaces need"
java -cp "$libraries" Survey.java org.apache.kafka.clients.producer.Producer org.apache.kafka.clients.consumer.Consumer 2>&1 | grep '^=='
echo "== What the border costs"; java -Xmx2g Cost.java 2>&1 | grep bytes; java -cp "$libraries" Load.java 2>&1 | grep client
