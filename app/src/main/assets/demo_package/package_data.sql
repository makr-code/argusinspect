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
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('a01_aktenzeichen', 'answer', '"AZ-2026-042"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('a02_kontrollanlass', 'answer', '"Regelkontrolle mit Schwerpunkt Lagerung und Dokumentation"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('b01_betreiber_identitaet', 'answer', '"Erfüllt"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('b02_verantwortliche_person', 'answer', '"Erfüllt"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c01_betriebstagebuch', 'answer', '"Abweichung"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c01_betriebstagebuch', 'finding', '"Einträge zu zwei Wartungsterminen fehlen im Betriebstagebuch."');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c01_betriebstagebuch', 'operator_statement', '"Die Wartungsbelege werden nachgereicht."');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c01_betriebstagebuch', 'evidence', '"Betriebstagebuch, Seiten 14–16"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c02_lagerung', 'answer', '"Nicht prüfbar"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c02_lagerung', 'reason', '"Der Lagerbereich war am Kontrolltag nicht zugänglich."');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c03_wartung', 'answer', '"Erfüllt"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('c04_pruefumfang', 'answer', '["Immissionsschutz","Abfall"]');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('d01_nachweise', 'answer', '"Betriebstagebuch, Wartungsnachweise und Stoffverzeichnis"');
INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('d02_fotohinweis', 'answer', '"Beispielfoto Lagerbereich und Anlagenübersicht"');
