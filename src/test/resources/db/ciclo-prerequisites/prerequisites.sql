-- PROVISIONAL TEST ONLY. Not V1, not a reconstruction of the Eranitor baseline.
-- Only the two referenced keys needed to exercise V2-V4, inferred from the contract.
CREATE TABLE smoke.usuario (idusuario BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY);
CREATE TABLE smoke.materia (
 idmateria BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 usuario_idusuario BIGINT NOT NULL REFERENCES smoke.usuario(idusuario),
 nome VARCHAR(255) NOT NULL
);
GRANT SELECT, INSERT, DELETE ON smoke.usuario, smoke.materia TO smoke_runtime;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA smoke TO smoke_runtime;
