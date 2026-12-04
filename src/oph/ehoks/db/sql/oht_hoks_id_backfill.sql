-- :name get-cursor :? :1
SELECT last_oht_id FROM oht_hoks_id_backfill_state

-- :name next-batch-end :? :1
SELECT max(id) AS batch_end
FROM (
    SELECT id
    FROM osaamisen_hankkimistavat
    WHERE id >= :first-id
    ORDER BY id
    LIMIT :batch-size
) batch

-- :name find-hoks-ids :? :*
-- Same mapping as oht_hoks_mapping, including soft-deleted history.
WITH mapping AS (
     select	oht.id as hankkimistapa_id,
    	osa.hoks_id
     from	hankittavat_ammat_tutkinnon_osat osa
     join	hankittavan_ammat_tutkinnon_osan_osaamisen_hankkimistavat osaoh
    	on (osa.id = osaoh.hankittava_ammat_tutkinnon_osa_id)
     join	osaamisen_hankkimistavat oht
    	on (osaoh.osaamisen_hankkimistapa_id = oht.id)
    union
     select	oht.id as hankkimistapa_id,
    	osa.hoks_id
     from	hankittavat_paikalliset_tutkinnon_osat osa
     join	hankittavan_paikallisen_tutkinnon_osan_osaamisen_hankkimistavat osaoh
    	on (osa.id = osaoh.hankittava_paikallinen_tutkinnon_osa_id)
     join	osaamisen_hankkimistavat oht
    	on (osaoh.osaamisen_hankkimistapa_id = oht.id)
    union
     select	oht.id as hankkimistapa_id,
    	osa.hoks_id
     from	hankittavat_yhteiset_tutkinnon_osat osa
     join	yhteisen_tutkinnon_osan_osa_alueet alue
    	on (osa.id = alue.yhteinen_tutkinnon_osa_id)
     join	yhteisen_tutkinnon_osan_osa_alueen_osaamisen_hankkimistavat alueoh
    	on (alue.id = alueoh.yhteisen_tutkinnon_osan_osa_alue_id)
     join	osaamisen_hankkimistavat oht
    	on (alueoh.osaamisen_hankkimistapa_id = oht.id)
)
SELECT mapping.hankkimistapa_id AS oht_id, mapping.hoks_id
FROM mapping
JOIN osaamisen_hankkimistavat oht ON oht.id = mapping.hankkimistapa_id
WHERE mapping.hankkimistapa_id BETWEEN :first-id AND :batch-end
  AND oht.hoks_id IS NULL

-- :name fill-hoks-ids! :! :n
UPDATE osaamisen_hankkimistavat oht
SET hoks_id = mapping.hoks_id
FROM (VALUES :t*:pairs) AS mapping(oht_id, hoks_id)
JOIN public.hoksit hoks ON hoks.id = mapping.hoks_id
WHERE oht.id = mapping.oht_id AND oht.hoks_id IS NULL

-- :name save-cursor! :! :n
UPDATE oht_hoks_id_backfill_state SET last_oht_id = :last-oht-id
