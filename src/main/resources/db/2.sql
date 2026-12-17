CREATE INDEX readings_by_time ON sensor_readings(recorded);
CREATE INDEX events_by_time ON event_logs(created);
CREATE INDEX alerts_by_time ON alerts(created);
CREATE INDEX tests_by_time ON stress_tests(started);
