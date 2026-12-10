-- B-12: synthetic test fixture, NOT the Eranitor V1 baseline.
CREATE TABLE smoke.probe (
    id INTEGER PRIMARY KEY,
    value VARCHAR(80) NOT NULL
);
GRANT SELECT, INSERT, UPDATE, DELETE ON smoke.probe TO smoke_runtime;
