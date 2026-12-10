import importlib.util
import pathlib
import unittest
from unittest.mock import patch
import json
import io
from contextlib import redirect_stdout, redirect_stderr
import tempfile
import time
from types import SimpleNamespace

SPEC = importlib.util.spec_from_file_location('safe_migrations', pathlib.Path(__file__).parents[1] / 'safe-migrations.py')
runner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(runner)

class RunnerValidationTest(unittest.TestCase):
    def test_exact_loopback_target(self):
        self.assertEqual(runner.validate_target('jdbc:postgresql://127.0.0.1:49152/eranitor_smoke', 49152),
                         'jdbc:postgresql://127.0.0.1:49152/eranitor_smoke')

    def test_rejects_redirection(self):
        for target in ['jdbc:postgresql://external.invalid:49152/eranitor_smoke',
                       'jdbc:postgresql://localhost:49152/eranitor_smoke',
                       'jdbc:postgresql://127.0.0.1:5432/eranitor_smoke',
                       'jdbc:postgresql://127.0.0.1:49152/other',
                       'jdbc:postgresql://127.0.0.1:49152/eranitor_smoke?socketFactory=evil',
                       'jdbc:postgresql://127.0.0.1:49152/eranitor_smoke?ssl=false']:
            with self.subTest(target=target):
                with self.assertRaises(runner.UnsafeConfiguration): runner.validate_target(target,49152)

    def test_rejects_inherited_overrides(self):
        for key in ['FLYWAY_URL','FLYWAY_CONFIG_FILES','SPRING_DATASOURCE_URL','JAVA_TOOL_OPTIONS',
                    'JDK_JAVA_OPTIONS','MAVEN_OPTS','MAVEN_ARGS','JAVA_OPTS','CLASSPATH','PGSERVICE']:
            with self.subTest(key=key):
                with self.assertRaises(runner.UnsafeConfiguration): runner.validate_environment({key:'simulated'})

    def test_missing_credential(self):
        for value in ['',None,'contains\nnewline']:
            with self.assertRaises(runner.UnsafeConfiguration): runner.validate_password(value)

    def test_no_unsanitized_error(self):
        with self.assertRaises(runner.UnsafeConfiguration) as error:
            runner.validate_target('jdbc:postgresql://user:sensitive@external.invalid/db',49152)
        self.assertNotIn('sensitive',str(error.exception))

    def authorization(self):
        return dict(containerId='a'*64, token='b'*32, port=49152,
                    url='jdbc:postgresql://127.0.0.1:49152/eranitor_smoke', user='smoke_migrator',
                    password='disposable', expiresAt=int(time.time())+300)

    def test_rejects_expired_or_extended_authorization(self):
        for expires in [0,int(time.time())+3600]:
            with self.assertRaises(runner.UnsafeConfiguration):
                runner.validate_authorization(dict(self.authorization(), expiresAt=expires))

    def test_rejects_wrong_role_or_injected_fields(self):
        for change in [dict(user='postgres'),dict(extra='simulated'),dict(token='bad')]:
            with self.assertRaises(runner.UnsafeConfiguration):
                runner.validate_authorization(dict(self.authorization(), **change))

    def test_authorization_must_be_private_file(self):
        with tempfile.TemporaryDirectory() as directory:
            path=pathlib.Path(directory)/'auth.json'
            path.write_text(json.dumps(self.authorization()))
            path.chmod(0o644)
            with self.assertRaises(runner.UnsafeConfiguration): runner.read_authorization(path)
            path.chmod(0o600)
            self.assertEqual(runner.read_authorization(path)['user'],'smoke_migrator')
            link=pathlib.Path(directory)/'link.json'
            link.symlink_to(path)
            with self.assertRaises(runner.UnsafeConfiguration): runner.read_authorization(link)

    def test_rejects_docker_identity_and_mount_mismatch(self):
        doc=self.authorization()
        container=dict(Id=doc['containerId'],State=dict(Running=True),
                       Config=dict(Image=runner.IMAGE, Labels={'com.eranitor.smoke':doc['token']}),
                       NetworkSettings=dict(Ports={'5432/tcp':[dict(HostPort='49152',HostIp='127.0.0.1')]}),Mounts=[])
        with patch.object(runner.subprocess,'run',return_value=SimpleNamespace(returncode=0,stdout=json.dumps([container]))):
            runner.inspect_container(doc)
        for change in [dict(Id='c'*64),dict(State=dict(Running=False)),dict(Mounts=[dict(Type='bind')]),
                       dict(NetworkSettings=dict(Ports={}))]:
            with patch.object(runner.subprocess,'run',return_value=SimpleNamespace(returncode=0,stdout=json.dumps([dict(container,**change)]))):
                with self.assertRaises(runner.UnsafeConfiguration): runner.inspect_container(doc)

    def test_rejects_maven_project_configuration(self):
        with tempfile.TemporaryDirectory() as directory:
            root=pathlib.Path(directory)
            (root/'.mvn').mkdir()
            for name in ['jvm.config','maven.config','extensions.xml']:
                path=root/'.mvn'/name
                path.write_text('simulated')
                with patch.object(runner,'ROOT',root):
                    with self.assertRaises(runner.UnsafeConfiguration): runner.inspect_config_sources()
                path.unlink()

    def test_rejects_flyway_home_config(self):
        with tempfile.TemporaryDirectory() as directory:
            root=pathlib.Path(directory)
            (root/'flyway.conf').write_text('simulated')
            with patch.object(runner.Path,'home',return_value=root):
                with self.assertRaises(runner.UnsafeConfiguration): runner.inspect_config_sources()

    def test_rejects_arbitrary_maven_arguments_and_goals(self):
        with patch.object(runner.sys, 'argv', ['safe-migrations.py', '--authorization', '/simulated', '--authorize-disposable', '--goal', 'clean']), redirect_stderr(io.StringIO()):
            with self.assertRaises(SystemExit) as error: runner.main()
            self.assertEqual(error.exception.code, 2)

    def test_execution_uses_isolated_pom_settings_and_sanitized_output(self):
        captured={}
        def fake_run(command, **kwargs):
            captured.update(command=command, **kwargs)
            captured['pom']=pathlib.Path(command[command.index('-f')+1]).read_text()
            captured['boundary']=(pathlib.Path(kwargs['cwd'])/'.mvn').is_dir()
            return SimpleNamespace(returncode=0, stdout=b'sensitive-placeholder', stderr=b'sensitive-placeholder')
        output=io.StringIO()
        with patch.object(runner, 'inspect_container'), patch.object(runner.subprocess, 'run', side_effect=fake_run), redirect_stdout(output):
            runner.execute(self.authorization(), 'validate')
        self.assertNotIn('sensitive-placeholder',output.getvalue())
        self.assertTrue(captured['boundary'], 'Maven must stop ancestor configuration discovery')
        self.assertEqual(captured['env']['MAVEN_BASEDIR'], str(captured['cwd']))
        self.assertEqual(captured['env']['MAVEN_SKIP_RC'], 'true')
        self.assertIn('-s',captured['command']); self.assertIn('-gs',captured['command'])
        self.assertEqual(captured['command'][-1], 'org.flywaydb:flyway-maven-plugin:11.14.1:validate')
        for setting in ['<baselineOnMigrate>false', '<cleanDisabled>true', '<validateOnMigrate>true', '/src/test/resources/db/smoke']:
            self.assertIn(setting,captured['pom'])

    def test_rejects_wildcard_nonloopback_and_extra_bindings(self):
        doc=self.authorization()
        for bindings in [[dict(HostIp=ip,HostPort='49152')] for ip in ['0.0.0.0','::','192.0.2.1','127.0.0.2']]+[
                [dict(HostIp='127.0.0.1',HostPort='49152'),dict(HostIp='0.0.0.0',HostPort='49152')],
                [dict(HostIp='127.0.0.1',HostPort='49153')]]:
            container=dict(Id=doc['containerId'],State=dict(Running=True),
                           Config=dict(Image=runner.IMAGE,Labels={'com.eranitor.smoke':doc['token']}),
                           NetworkSettings=dict(Ports={'5432/tcp':bindings}),Mounts=[])
            with self.subTest(bindings=bindings), patch.object(runner.subprocess,'run',return_value=SimpleNamespace(returncode=0,stdout=json.dumps([container]))):
                with self.assertRaises(runner.UnsafeConfiguration): runner.inspect_container(doc)

    def test_expiration_during_identity_check_never_starts_maven(self):
        clock=[1000]
        doc=dict(self.authorization(),expiresAt=1010)
        def delayed_inspect(document): clock[0]=1011
        with patch.object(runner.time,'time',side_effect=lambda:clock[0]), patch.object(runner,'inspect_container',side_effect=delayed_inspect), patch.object(runner.subprocess,'run') as maven:
            runner.validate_authorization(doc)
            with self.assertRaises(runner.UnsafeConfiguration): runner.execute(doc,'validate')
            maven.assert_not_called()

    def test_rejected_configuration_never_starts_maven(self):
        args=['safe-migrations.py','--authorization','/simulated','--authorize-disposable','--goal','validate']
        for environment in [{'FLYWAY_URL':'simulated'},{'JAVA_TOOL_OPTIONS':'simulated'},{'SPRING_CONFIG_IMPORT':'simulated'}]:
            with self.subTest(environment=environment), patch.object(runner.sys,'argv',args), patch.dict(runner.os.environ,environment,clear=True), patch.object(runner.subprocess,'run') as maven, redirect_stderr(io.StringIO()):
                self.assertEqual(runner.main(),1)
                maven.assert_not_called()

    def test_rejects_extra_published_port_even_with_valid_postgresql_binding(self):
        doc=self.authorization()
        container=dict(Id=doc['containerId'],State=dict(Running=True),
                       Config=dict(Image=runner.IMAGE,Labels={'com.eranitor.smoke':doc['token']}),
                       NetworkSettings=dict(Ports={
                           '5432/tcp':[dict(HostIp='127.0.0.1',HostPort='49152')],
                           '9999/tcp':[dict(HostIp='0.0.0.0',HostPort='49153')]}),Mounts=[])
        with patch.object(runner.subprocess,'run',return_value=SimpleNamespace(returncode=0,stdout=json.dumps([container]))):
            with self.assertRaises(runner.UnsafeConfiguration): runner.inspect_container(doc)

    def test_invalid_authorization_never_reaches_maven(self):
        for change in [dict(user='postgres'),dict(password=''),dict(url='jdbc:postgresql://127.0.0.1:49152/other'),dict(token='bad')]:
            with self.subTest(change=change), patch.object(runner.subprocess,'run') as maven:
                with self.assertRaises(runner.UnsafeConfiguration): runner.execute(dict(self.authorization(),**change),'validate')
                maven.assert_not_called()

if __name__ == '__main__': unittest.main()
