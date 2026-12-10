-- All functions are SECURITY INVOKER. Root locks precede execution locks.
-- Privileged DDL/disabled triggers are outside the ordinary SQL guarantee.
CREATE FUNCTION "${ciclo_schema}".ciclo_exigir_read_committed() RETURNS void
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
BEGIN
 IF current_setting('transaction_isolation') <> 'read committed' THEN
  RAISE EXCEPTION 'Study cycle writes require READ COMMITTED' USING ERRCODE='25001';
 END IF;
END $$;

CREATE FUNCTION "${ciclo_schema}".ciclo_bloquear_raiz(p_id bigint) RETURNS void
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_ativo boolean;
BEGIN
 PERFORM "${ciclo_schema}".ciclo_exigir_read_committed();
 SELECT ativo INTO v_ativo FROM "${ciclo_schema}".ciclo WHERE id_ciclo=p_id FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Cycle not found' USING ERRCODE='23503'; END IF;
 IF NOT v_ativo THEN RAISE EXCEPTION 'Archived cycle is immutable' USING ERRCODE='23514'; END IF;
END $$;

CREATE FUNCTION "${ciclo_schema}".ciclo_bloquear_execucao(p_id bigint)
RETURNS "${ciclo_schema}".execucao_ciclo
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_ciclo bigint; v_exec "${ciclo_schema}".execucao_ciclo;
BEGIN
 -- Discovery without lock; the hierarchy cannot be reassigned by a writer.
 SELECT ciclo_id INTO v_ciclo FROM "${ciclo_schema}".execucao_ciclo WHERE id_execucao=p_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Execution not found' USING ERRCODE='23503'; END IF;
 PERFORM "${ciclo_schema}".ciclo_bloquear_raiz(v_ciclo);
 SELECT * INTO v_exec FROM "${ciclo_schema}".execucao_ciclo WHERE id_execucao=p_id FOR UPDATE;
 IF NOT FOUND OR v_exec.ciclo_id <> v_ciclo THEN
  RAISE EXCEPTION 'Execution hierarchy changed' USING ERRCODE='23503';
 END IF;
 IF v_exec.status <> 'EM_ANDAMENTO' THEN
  RAISE EXCEPTION 'Terminal execution is immutable' USING ERRCODE='23514';
 END IF;
 RETURN v_exec;
END $$;

CREATE FUNCTION "${ciclo_schema}".ciclo_guardar_raiz() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
BEGIN
 PERFORM "${ciclo_schema}".ciclo_exigir_read_committed();
 IF TG_OP='INSERT' THEN
  IF NOT NEW.ativo THEN RAISE EXCEPTION 'Cycle must start active' USING ERRCODE='23514'; END IF;
  RETURN NEW;
 END IF;
 IF NOT OLD.ativo THEN RAISE EXCEPTION 'Archived cycle is immutable' USING ERRCODE='23514'; END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 IF NEW.id_ciclo <> OLD.id_ciclo OR NEW.usuario_id <> OLD.usuario_id THEN
  RAISE EXCEPTION 'Cycle identity is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_ciclo_terminal BEFORE INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".ciclo
FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_guardar_raiz();

CREATE FUNCTION "${ciclo_schema}".ciclo_guardar_vinculo() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_id bigint;
BEGIN
 PERFORM "${ciclo_schema}".ciclo_exigir_read_committed();
 IF TG_OP='DELETE' THEN v_id:=OLD.ciclo_id; ELSE v_id:=NEW.ciclo_id; END IF;
 IF TG_OP='UPDATE' AND (NEW.ciclo_id<>OLD.ciclo_id OR NEW.id_ciclo_materia<>OLD.id_ciclo_materia) THEN
  RAISE EXCEPTION 'Link identity and cycle cannot be reassigned' USING ERRCODE='23514';
 END IF;
 PERFORM "${ciclo_schema}".ciclo_bloquear_raiz(v_id);
 -- Separate command after the lock: a fresh READ COMMITTED snapshot is essential.
 IF TG_OP='INSERT' THEN
  IF (SELECT count(*) FROM "${ciclo_schema}".ciclo_materia WHERE ciclo_id=v_id)>=40 THEN
   RAISE EXCEPTION 'Cycle subject limit is 40' USING ERRCODE='23514';
  END IF;
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_ciclo_materia_ativa BEFORE INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".ciclo_materia
FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_guardar_vinculo();

CREATE FUNCTION "${ciclo_schema}".ciclo_validar_arquivo() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_id bigint;
BEGIN
 IF TG_TABLE_NAME='ciclo' THEN v_id:=NEW.id_ciclo;
 ELSIF TG_OP='DELETE' THEN v_id:=OLD.ciclo_id; ELSE v_id:=NEW.ciclo_id; END IF;
 IF EXISTS (SELECT 1 FROM "${ciclo_schema}".ciclo c WHERE c.id_ciclo=v_id AND NOT c.ativo
    AND EXISTS (SELECT 1 FROM "${ciclo_schema}".ciclo_materia cm WHERE cm.ciclo_id=v_id)) THEN
  RAISE EXCEPTION 'Archived cycle retains configuration links' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER trg_ciclo_arquivado_sem_vinculos AFTER UPDATE ON "${ciclo_schema}".ciclo
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_validar_arquivo();
CREATE CONSTRAINT TRIGGER trg_ciclo_arquivado_sem_vinculos AFTER INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".ciclo_materia
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_validar_arquivo();

CREATE FUNCTION "${ciclo_schema}".ciclo_guardar_execucao() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
BEGIN
 PERFORM "${ciclo_schema}".ciclo_exigir_read_committed();
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Execution cannot be deleted' USING ERRCODE='23514'; END IF;
 IF TG_OP='INSERT' THEN
  PERFORM "${ciclo_schema}".ciclo_bloquear_raiz(NEW.ciclo_id);
  IF NEW.status<>'EM_ANDAMENTO' OR NEW.encerrada_em IS NOT NULL OR NEW.composicao_selada THEN
   RAISE EXCEPTION 'Execution must start open and unsealed' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
 END IF;
 PERFORM "${ciclo_schema}".ciclo_bloquear_raiz(OLD.ciclo_id);
 IF OLD.status<>'EM_ANDAMENTO' THEN RAISE EXCEPTION 'Terminal execution is immutable' USING ERRCODE='23514'; END IF;
 IF NOT OLD.composicao_selada AND NEW.composicao_selada
    AND (to_jsonb(NEW)-'composicao_selada')=(to_jsonb(OLD)-'composicao_selada') THEN RETURN NEW; END IF;
 IF OLD.composicao_selada AND NEW.composicao_selada AND NEW.status IN ('CONCLUIDA','INTERROMPIDA')
    AND NEW.encerrada_em IS NOT NULL
    AND (to_jsonb(NEW)-ARRAY['status','encerrada_em'])=(to_jsonb(OLD)-ARRAY['status','encerrada_em']) THEN RETURN NEW; END IF;
 RAISE EXCEPTION 'Invalid execution transition or frozen snapshot change' USING ERRCODE='23514';
END $$;
CREATE TRIGGER trg_execucao_transicao BEFORE INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".execucao_ciclo
FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_guardar_execucao();

CREATE FUNCTION "${ciclo_schema}".ciclo_guardar_snapshot() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_exec "${ciclo_schema}".execucao_ciclo;
BEGIN
 PERFORM "${ciclo_schema}".ciclo_exigir_read_committed();
 IF TG_OP='UPDATE' THEN
  -- Only the FK's nested action, after the referenced subject disappeared, may null the link.
  IF pg_trigger_depth()>1 AND OLD.materia_id IS NOT NULL AND NEW.materia_id IS NULL
     AND (to_jsonb(NEW)-'materia_id')=(to_jsonb(OLD)-'materia_id')
     AND NOT EXISTS (SELECT 1 FROM "${ciclo_schema}".materia WHERE idmateria=OLD.materia_id) THEN RETURN NEW; END IF;
 END IF;
 IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'Execution snapshot is append-only' USING ERRCODE='23514'; END IF;
 v_exec:="${ciclo_schema}".ciclo_bloquear_execucao(NEW.execucao_id);
 IF v_exec.composicao_selada THEN RAISE EXCEPTION 'Execution composition is sealed' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_execucao_materia_append_only BEFORE INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".execucao_materia
FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_guardar_snapshot();

CREATE FUNCTION "${ciclo_schema}".ciclo_guardar_sessao() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_exec "${ciclo_schema}".execucao_ciclo;
BEGIN
 PERFORM "${ciclo_schema}".ciclo_exigir_read_committed();
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Session cannot be deleted' USING ERRCODE='23514'; END IF;
 IF TG_OP='UPDATE' THEN
  IF OLD.concluida_em IS NOT NULL OR NEW.concluida_em IS NULL
     OR (to_jsonb(NEW)-'concluida_em')<>(to_jsonb(OLD)-'concluida_em') THEN
   RAISE EXCEPTION 'Only first session completion is allowed' USING ERRCODE='23514';
  END IF;
 END IF;
 v_exec:="${ciclo_schema}".ciclo_bloquear_execucao(NEW.execucao_id);
 IF TG_OP='INSERT' AND (v_exec.composicao_selada OR NEW.concluida_em IS NOT NULL) THEN
  RAISE EXCEPTION 'Session requires unsealed composition and pending state' USING ERRCODE='23514';
 END IF;
 IF TG_OP='UPDATE' AND NOT v_exec.composicao_selada THEN
  RAISE EXCEPTION 'Completion requires sealed composition' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_sessao_transicao BEFORE INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".sessao_ciclo
FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_guardar_sessao();

CREATE FUNCTION "${ciclo_schema}".ciclo_validar_composicao() RETURNS trigger
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog AS $$
DECLARE v_id bigint; v_exec "${ciclo_schema}".execucao_ciclo;
BEGIN
 IF TG_TABLE_NAME='execucao_ciclo' THEN v_id:=NEW.id_execucao;
 ELSIF TG_OP='DELETE' THEN v_id:=OLD.execucao_id; ELSE v_id:=NEW.execucao_id; END IF;
 SELECT * INTO v_exec FROM "${ciclo_schema}".execucao_ciclo WHERE id_execucao=v_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Execution missing at validation' USING ERRCODE='23503'; END IF;
 IF NOT v_exec.composicao_selada
    OR (SELECT count(*) FROM "${ciclo_schema}".sessao_ciclo WHERE execucao_id=v_id)<>v_exec.disponibilidade_horas
    OR (SELECT coalesce(sum(sessoes_planejadas),0) FROM "${ciclo_schema}".execucao_materia WHERE execucao_id=v_id)<>v_exec.disponibilidade_horas
    OR EXISTS (SELECT 1 FROM "${ciclo_schema}".execucao_materia em WHERE em.execucao_id=v_id
        AND em.sessoes_planejadas<>(SELECT count(*) FROM "${ciclo_schema}".sessao_ciclo s WHERE s.execucao_materia_id=em.id_execucao_materia)) THEN
  RAISE EXCEPTION 'Execution requires sealing and all three session invariants' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER trg_execucao_criada AFTER INSERT ON "${ciclo_schema}".execucao_ciclo
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_validar_composicao();
CREATE CONSTRAINT TRIGGER trg_execucao_materia_sessoes_check AFTER INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".execucao_materia
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_validar_composicao();
CREATE CONSTRAINT TRIGGER trg_execucao_total_sessoes AFTER INSERT OR UPDATE OR DELETE ON "${ciclo_schema}".sessao_ciclo
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION "${ciclo_schema}".ciclo_validar_composicao();
