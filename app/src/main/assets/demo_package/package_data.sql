CREATE TABLE package_metadata (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
CREATE TABLE package_answers (
    question_id TEXT NOT NULL,
    field_id TEXT NOT NULL,
    value_json TEXT NOT NULL,
    PRIMARY KEY (question_id, field_id)
);
INSERT INTO package_metadata (key, value) VALUES ('package_id', 'demo_argus');
INSERT INTO package_metadata (key, value) VALUES ('package_version', '1.0');
INSERT INTO package_metadata (key, value) VALUES ('title', 'Demo-Anlagenüberwachung');
INSERT INTO package_metadata (key, value) VALUES ('facility_id', 'demo_facility');
INSERT INTO package_metadata (key, value) VALUES ('facility_name', 'Beispielanlage');
INSERT INTO package_metadata (key, value) VALUES ('location', 'Beispielort');
INSERT INTO package_metadata (key, value) VALUES ('permit_number', 'G-2017-01');
INSERT INTO package_metadata (key, value) VALUES ('checklist_id', 'demo_checklist');
INSERT INTO package_metadata (key, value) VALUES ('checklist_version', '1.0');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('b01_betreiber_identitaet', 'answer', 'null');
