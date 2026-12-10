-- Explicit session settings required from a separately authorized migration connection:
-- eranitor.runtime_role: existing non-owner, non-privileged, membership-free runtime role.
-- eranitor.public_roles: JSON array of existing public-access roles (explicit [] permitted).
-- No role names or operational credentials are embedded in this migration.
DO $$
DECLARE
 v_runtime text := nullif(current_setting('eranitor.runtime_role',true),'');
 v_public jsonb := nullif(current_setting('eranitor.public_roles',true),'')::jsonb;
 v_role text; v_grantee text; v_table text; v_column text; v_function record; v_sequence text;
 v_tables text[] := ARRAY['ciclo','ciclo_materia','execucao_ciclo','execucao_materia','sessao_ciclo'];
BEGIN
 IF v_runtime IS NULL OR v_public IS NULL OR jsonb_typeof(v_public)<>'array' THEN
  RAISE EXCEPTION 'Explicit runtime and public role inventory required';
 END IF;
 IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname=v_runtime AND NOT rolsuper
    AND NOT rolcreaterole AND NOT rolcreatedb AND NOT rolreplication AND NOT rolbypassrls)
    OR v_runtime=current_user
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_namespace n JOIN pg_catalog.pg_roles r ON r.oid=n.nspowner WHERE n.nspname='${ciclo_schema}' AND r.rolname=v_runtime)
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_database d JOIN pg_catalog.pg_roles r ON r.oid=d.datdba WHERE d.datname=current_database() AND r.rolname=v_runtime)
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_auth_members m JOIN pg_catalog.pg_roles r ON r.oid=m.member WHERE r.rolname=v_runtime)
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
       JOIN pg_catalog.pg_roles r ON r.oid=c.relowner
       WHERE n.nspname='${ciclo_schema}' AND c.relname=ANY(v_tables) AND r.rolname=v_runtime) THEN
  RAISE EXCEPTION 'Runtime must be a distinct unprivileged non-owner without memberships';
 END IF;
 IF EXISTS (SELECT 1 FROM jsonb_array_elements(v_public) e WHERE jsonb_typeof(e)<>'string') THEN
  RAISE EXCEPTION 'Public role inventory must contain strings';
 END IF;
 FOR v_role IN SELECT jsonb_array_elements_text(v_public) LOOP
  IF v_role=v_runtime OR v_role=current_user
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_namespace n JOIN pg_catalog.pg_roles r ON r.oid=n.nspowner WHERE n.nspname='${ciclo_schema}' AND r.rolname=v_role)
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_database d JOIN pg_catalog.pg_roles r ON r.oid=d.datdba WHERE d.datname=current_database() AND r.rolname=v_role) OR NOT EXISTS
    (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname=v_role AND NOT rolsuper AND NOT rolcreaterole AND NOT rolcreatedb AND NOT rolbypassrls AND NOT rolreplication)
    OR EXISTS (SELECT 1 FROM pg_catalog.pg_auth_members m JOIN pg_catalog.pg_roles r ON r.oid=m.member WHERE r.rolname=v_role) THEN
   RAISE EXCEPTION 'Public access role inventory is invalid or privileged';
  END IF;
 END LOOP;
 -- Revoke table AND column ACLs; table REVOKE alone does not remove column grants.
 FOR v_grantee IN SELECT 'PUBLIC' UNION SELECT format('%I',v_runtime)
    UNION SELECT format('%I',jsonb_array_elements_text(v_public)) LOOP
  EXECUTE format('REVOKE CREATE ON SCHEMA %I FROM %s','${ciclo_schema}',v_grantee);
  FOREACH v_table IN ARRAY v_tables LOOP
   EXECUTE format('REVOKE ALL ON TABLE %I.%I FROM %s','${ciclo_schema}',v_table,v_grantee);
   FOR v_column IN SELECT a.attname FROM pg_catalog.pg_attribute a
      WHERE a.attrelid=format('%I.%I','${ciclo_schema}',v_table)::regclass AND a.attnum>0 AND NOT a.attisdropped LOOP
    EXECUTE format('REVOKE ALL (%I) ON TABLE %I.%I FROM %s',v_column,'${ciclo_schema}',v_table,v_grantee);
   END LOOP;
   SELECT pg_catalog.pg_get_serial_sequence(format('%I.%I','${ciclo_schema}',v_table),
     CASE v_table WHEN 'ciclo' THEN 'id_ciclo' WHEN 'ciclo_materia' THEN 'id_ciclo_materia'
       WHEN 'execucao_ciclo' THEN 'id_execucao' WHEN 'execucao_materia' THEN 'id_execucao_materia' ELSE 'id_sessao' END) INTO v_sequence;
   EXECUTE format('REVOKE ALL ON SEQUENCE %s FROM %s',v_sequence,v_grantee);
  END LOOP;
  FOR v_function IN SELECT p.oid::regprocedure AS signature FROM pg_catalog.pg_proc p
      JOIN pg_catalog.pg_namespace n ON n.oid=p.pronamespace
      WHERE n.nspname='${ciclo_schema}' AND p.proname IN
        ('ciclo_exigir_read_committed','ciclo_bloquear_raiz','ciclo_bloquear_execucao','ciclo_guardar_raiz',
         'ciclo_guardar_vinculo','ciclo_validar_arquivo','ciclo_guardar_execucao','ciclo_guardar_snapshot',
         'ciclo_guardar_sessao','ciclo_validar_composicao') LOOP
   EXECUTE format('REVOKE ALL ON FUNCTION %s FROM %s',v_function.signature,v_grantee);
  END LOOP;
 END LOOP;
 EXECUTE format('GRANT USAGE ON SCHEMA %I TO %I','${ciclo_schema}',v_runtime);
 EXECUTE format('REVOKE CREATE ON SCHEMA %I FROM PUBLIC, %I','${ciclo_schema}',v_runtime);
 FOREACH v_table IN ARRAY v_tables LOOP
  EXECUTE format('GRANT SELECT, INSERT ON TABLE %I.%I TO %I','${ciclo_schema}',v_table,v_runtime);
  SELECT pg_catalog.pg_get_serial_sequence(format('%I.%I','${ciclo_schema}',v_table),
     CASE v_table WHEN 'ciclo' THEN 'id_ciclo' WHEN 'ciclo_materia' THEN 'id_ciclo_materia'
       WHEN 'execucao_ciclo' THEN 'id_execucao' WHEN 'execucao_materia' THEN 'id_execucao_materia' ELSE 'id_sessao' END) INTO v_sequence;
  EXECUTE format('GRANT USAGE ON SEQUENCE %s TO %I',v_sequence,v_runtime);
 END LOOP;
 EXECUTE format('GRANT UPDATE (disponibilidade_horas,versao_config,epoca_inicio_em,ativo,arquivado_em,config_arquivada) ON %I.ciclo TO %I','${ciclo_schema}',v_runtime);
 EXECUTE format('GRANT UPDATE (status,encerrada_em,composicao_selada) ON %I.execucao_ciclo TO %I','${ciclo_schema}',v_runtime);
 EXECUTE format('GRANT UPDATE (concluida_em) ON %I.sessao_ciclo TO %I','${ciclo_schema}',v_runtime);
 EXECUTE format('GRANT DELETE ON %I.ciclo_materia TO %I','${ciclo_schema}',v_runtime);
 -- Helpers called by invoker triggers need EXECUTE; trigger functions themselves are not an API.
 EXECUTE format('GRANT EXECUTE ON FUNCTION %I.ciclo_exigir_read_committed(), %I.ciclo_bloquear_raiz(bigint), %I.ciclo_bloquear_execucao(bigint) TO %I',
   '${ciclo_schema}','${ciclo_schema}','${ciclo_schema}',v_runtime);
END $$;
