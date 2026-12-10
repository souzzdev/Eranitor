#!/usr/bin/env python3
"""B-09: local disposable smoke only. No general Maven argument passthrough.

This guards accidental configuration inheritance, not a hostile user who can edit
this repository or control Docker. The Maven profile alone is not a boundary.
"""
import argparse
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
IMAGE = 'postgres:17.7-bookworm'
JAVA = Path('/usr/lib/jvm/java-21-openjdk')
FORBIDDEN = {'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', 'JAVA_OPTS', 'MAVEN_OPTS', 'MAVEN_ARGS',
             'CLASSPATH', 'MAVEN_PROJECTBASEDIR', 'MAVEN_CONFIG', 'MAVEN_HOME', 'M2_HOME',
             'MVNW_REPOURL', 'MVNW_USERNAME', 'MVNW_PASSWORD'}

class UnsafeConfiguration(Exception):
    pass

def fail():
    raise UnsafeConfiguration('Migration invocation rejected; no connection authorized')

def validate_environment(environment):
    for key, value in environment.items():
        if value and (key in FORBIDDEN or key.startswith(('FLYWAY_', 'SPRING_', 'PG', 'MAVEN_', 'MVNW_', 'ERANITOR_MIGRATION_'))):
            fail()

def validate_password(value):
    if not isinstance(value, str) or not value or not re.fullmatch(r'[A-Za-z0-9_-]{1,128}', value):
        fail()

def validate_target(url, port):
    if type(port) is not int or not 1024 <= port <= 65535:
        fail()
    if url != f'jdbc:postgresql://127.0.0.1:{port}/eranitor_smoke':
        fail()
    return url

def validate_authorization(document):
    required = {'containerId', 'token', 'port', 'url', 'user', 'password', 'expiresAt'}
    if not isinstance(document, dict) or set(document) != required:
        fail()
    if not re.fullmatch('[a-f0-9]{64}', str(document['containerId'])):
        fail()
    if not re.fullmatch('[a-f0-9]{32}', str(document['token'])) or document['user'] != 'smoke_migrator':
        fail()
    now = time.time()
    if type(document['expiresAt']) is not int or not now < document['expiresAt'] <= now + 900:
        fail()
    validate_target(document['url'], document['port'])
    validate_password(document['password'])
    return document

def read_authorization(path):
    info = path.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or stat.S_IMODE(info.st_mode) != 0o600 or info.st_size > 4096:
        fail()
    return validate_authorization(json.loads(path.read_text()))

def inspect_container(document):
    # A fixed local endpoint prevents inherited Docker context/DOCKER_HOST redirection.
    result = subprocess.run(['/usr/bin/docker', '--host', 'unix:///var/run/docker.sock',
                             'inspect', document['containerId']], capture_output=True, text=True, timeout=15)
    if result.returncode:
        fail()
    containers = json.loads(result.stdout)
    if len(containers) != 1:
        fail()
    container = containers[0]
    published = container.get('NetworkSettings', {}).get('Ports', {})
    bindings = published.get('5432/tcp', [])
    if (container.get('Id') != document['containerId'] or not container.get('State', {}).get('Running')
            or container.get('Config', {}).get('Image') != IMAGE
            or container.get('Config', {}).get('Labels', {}).get('com.eranitor.smoke') != document['token']
            or any(m.get('Type') == 'bind' for m in container.get('Mounts', []))
            or set(published) != {'5432/tcp'}
            or len(bindings) != 1
            or bindings[0].get('HostPort') != str(document['port'])
            or bindings[0].get('HostIp') != '127.0.0.1'):
        fail()

def inspect_config_sources():
    for name in ['jvm.config', 'maven.config', 'extensions.xml']:
        if (ROOT / '.mvn' / name).exists():
            fail()
    # Never silently load Flyway home config. Maven settings are replaced below.
    if (Path.home() / 'flyway.conf').exists() or (ROOT / 'flyway.conf').exists() or (ROOT / 'flyway.toml').exists():
        fail()
    if 'JAVA_VERSION="21.' not in (JAVA / 'release').read_text():
        fail()

def isolated_pom():
    ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
    source = ET.parse(ROOT / 'pom.xml').getroot()
    plugin = source.find("m:profiles/m:profile[m:id='db-migrations']/m:build/m:plugins/m:plugin", ns)
    if plugin is None or plugin.find('m:executions', ns) is not None:
        fail()
    # The controlled runner pins flags and location instead of trusting editable profile settings.
    return f'''<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion><groupId>com.eranitor.test</groupId>
    <artifactId>disposable-smoke-runner</artifactId><version>1</version>
    <build><plugins><plugin><groupId>org.flywaydb</groupId><artifactId>flyway-maven-plugin</artifactId><version>11.14.1</version>
    <configuration><url>${{env.ERANITOR_MIGRATION_URL}}</url><user>${{env.ERANITOR_MIGRATION_USER}}</user>
    <password>${{env.ERANITOR_MIGRATION_PASSWORD}}</password><baselineOnMigrate>false</baselineOnMigrate>
    <cleanDisabled>true</cleanDisabled><validateOnMigrate>true</validateOnMigrate><createSchemas>false</createSchemas>
    <schemas><schema>smoke</schema></schemas><defaultSchema>smoke</defaultSchema>
    <locations><location>filesystem:{ROOT}/src/test/resources/db/smoke</location></locations></configuration>
    <dependencies><dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId><version>11.14.1</version></dependency>
    <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><version>42.7.14</version></dependency></dependencies>
    </plugin></plugins></build></project>'''

def execute(document, goal):
    validate_authorization(document)
    with tempfile.TemporaryDirectory(prefix='eranitor-runner-') as directory:
        work = Path(directory)
        # Stop Maven's upward search before /tmp/.mvn or /.mvn can inject options.
        (work / '.mvn').mkdir()
        (work / 'pom.xml').write_text(isolated_pom())
        settings = work / 'settings.xml'
        settings.write_text('<settings xmlns="http://maven.apache.org/SETTINGS/1.2.0"/>')
        environment = {'PATH': '/usr/bin:/bin', 'HOME': str(Path.home()), 'JAVA_HOME': str(JAVA), 'MAVEN_SKIP_RC': 'true', 'MAVEN_BASEDIR': str(work),
                       'ERANITOR_MIGRATION_URL': document['url'], 'ERANITOR_MIGRATION_USER': document['user'],
                       'ERANITOR_MIGRATION_PASSWORD': document['password']}
        # No lifecycle, user-supplied JVM options, settings, extensions or arbitrary goals.
        command = [str(ROOT / 'mvnw'), '-B', '-ntp', '-s', str(settings), '-gs', str(settings),
                   '-f', str(work / 'pom.xml'), f'org.flywaydb:flyway-maven-plugin:11.14.1:{goal}']
        inspect_container(document)
        # Identity inspection and temporary-file work may outlive the authorization.
        # Recheck every field at the last boundary before Maven can open JDBC.
        validate_authorization(document)
        result = subprocess.run(command, cwd=work, env=environment, capture_output=True, timeout=180)
        # Maven/Flyway output may contain URLs or passwords on failure; never forward it.
        if result.returncode:
            raise UnsafeConfiguration('Controlled smoke migration failed; output withheld')
        print('Controlled disposable smoke operation succeeded: ' + goal)

def main():
    parser = argparse.ArgumentParser(description='Authorized disposable PostgreSQL smoke only')
    parser.add_argument('--authorization', required=True, type=Path)
    parser.add_argument('--authorize-disposable', required=True, action='store_true')
    parser.add_argument('--goal', required=True, choices=['info', 'validate', 'migrate'])
    parser.add_argument('--check-only', action='store_true')
    args = parser.parse_args()
    stage = 'environment'
    try:
        validate_environment(os.environ)
        stage = 'configuration'
        inspect_config_sources()
        stage = 'authorization'
        document = read_authorization(args.authorization)
        stage = 'container identity'
        inspect_container(document)
        if args.check_only:
            print('Disposable target authorization verified; no JDBC connection opened')
        else:
            stage = 'isolated Maven execution'
            execute(document, args.goal)
    except (UnsafeConfiguration, OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError):
        print('Controlled migration rejected or failed at ' + stage + '; sensitive details withheld', file=sys.stderr)
        return 1
    return 0

if __name__ == '__main__':
    sys.exit(main())
