-- 1) OK: no trailing comma; conflict on PK (id)
INSERT INTO mosque (id, name, address) VALUES
('al-jamia','Al Masjid Al Jamia','655 W 8th Ave, Vancouver, BC V5Z 1C7')
ON CONFLICT (id) DO NOTHING;

-- 2) Provide 5 values in the declared order; pick an actual "kind"
INSERT INTO source (mosque_id, kind, url, connector, enabled) VALUES
('al-jamia','web','https://www.mosqueprayertimes.com/aljamia','jamia', true)
ON CONFLICT DO NOTHING;  -- or ON CONFLICT (mosque_id, url) DO NOTHING if you have that unique index
