INSERT INTO mosque (id, name, address) VALUES
('ul-haqq','Masjid Ul Haqq','4162 Welwyn St, Vancouver, BC'),
('mac-vancouver','MAC Centre Vancouver','2122 Kingsway, Vancouver, BC')
ON CONFLICT (id) DO NOTHING;

INSERT INTO source (mosque_id, kind, url, connector, enabled) VALUES
('ul-haqq','html','https://awqat.net/Masjids/BCHaqq/haqq.html','awqat',true),
('mac-vancouver','html','https://www.awqat.net/Masjids/BCMAC/macvancouver.html','awqat',true)
ON CONFLICT DO NOTHING;
