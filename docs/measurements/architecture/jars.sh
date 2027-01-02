#!/bin/sh
# Circles between the packages of known Java libraries. Needs Maven and a JDK; loads the libraries into a new directory.
here=$(cd "$(dirname "$0")" && pwd); work=$(mktemp -d); cd "$work"
for a in org.springframework:spring-core:6.2.1 org.springframework:spring-context:6.2.1 org.springframework:spring-web:6.2.1 \
    com.google.guava:guava:33.4.0-jre org.apache.kafka:kafka-clients:3.9.0 com.fasterxml.jackson.core:jackson-databind:2.18.2 \
    org.hibernate.orm:hibernate-core:6.6.4.Final org.apache.lucene:lucene-core:10.1.0 org.apache.tomcat.embed:tomcat-embed-core:10.1.34 \
    org.eclipse.jgit:org.eclipse.jgit:7.1.0.202411261347-r org.junit.jupiter:junit-jupiter-engine:5.11.4 com.tngtech.archunit:archunit:1.3.0 \
    org.postgresql:postgresql:42.7.4 com.h2database:h2:2.3.232 org.assertj:assertj-core:3.27.0; do
    mvn -q dependency:copy -Dartifact=$a -DoutputDirectory=jars -Dmdep.useBaseVersion=true
done
PYTHONPATH="$here" python3 - <<'P'
import glob, os, re, shutil, subprocess, zipfile
from cycles import report
for jar in sorted(glob.glob('jars/*.jar')):
    shutil.rmtree('x', ignore_errors=True)
    with zipfile.ZipFile(jar) as z:    # without module-info, jdeps does not ask for the other modules
        z.extractall('x', [n for n in z.namelist() if n.endswith('.class') and not n.startswith('META-INF') and not n.endswith('module-info.class')])
    out = subprocess.run(['jdeps', '-verbose:package', '-filter:none', '--ignore-missing-deps', 'x'], capture_output=True, text=True).stdout
    edges, own, current = set(), set(), None
    for line in out.split('\n'):
        m = re.match(r'^   (\S+) +-> (\S+)', line)
        if m: current = m[1]; own.add(current)
        m = m and m[2] or (re.match(r'^ +-> (\S+)', line) or [0, None])[1]
        if current and m: edges.add((current, m))
    report(os.path.basename(jar), {(a, b) for a, b in edges if b in own and a != b})
P
