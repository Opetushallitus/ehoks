-- :name fill-hoks-ids! :! :n
-- Same mapping as oht_hoks_mapping, including soft-deleted history.
WITH batch AS (
    SELECT id
    FROM osaamisen_hankkimistavat
    WHERE hoks_id IS NULL
    ORDER BY id
    LIMIT :batch-size
), mapping AS (
    SELECT osaoh.osaamisen_hankkimistapa_id AS hankkimistapa_id, osa.hoks_id
    FROM hankittavat_ammat_tutkinnon_osat osa
    JOIN hankittavan_ammat_tutkinnon_osan_osaamisen_hankkimistavat osaoh
        ON osa.id = osaoh.hankittava_ammat_tutkinnon_osa_id
    WHERE osaoh.osaamisen_hankkimistapa_id BETWEEN
        (SELECT min(id) FROM batch) AND (SELECT max(id) FROM batch)

    UNION

    SELECT osaoh.osaamisen_hankkimistapa_id AS hankkimistapa_id, osa.hoks_id
    FROM hankittavat_paikalliset_tutkinnon_osat osa
    JOIN hankittavan_paikallisen_tutkinnon_osan_osaamisen_hankkimistavat osaoh
        ON osa.id = osaoh.hankittava_paikallinen_tutkinnon_osa_id
    WHERE osaoh.osaamisen_hankkimistapa_id BETWEEN
        (SELECT min(id) FROM batch) AND (SELECT max(id) FROM batch)

    UNION

    SELECT alueoh.osaamisen_hankkimistapa_id AS hankkimistapa_id, osa.hoks_id
    FROM hankittavat_yhteiset_tutkinnon_osat osa
    JOIN yhteisen_tutkinnon_osan_osa_alueet alue
        ON osa.id = alue.yhteinen_tutkinnon_osa_id
    JOIN yhteisen_tutkinnon_osan_osa_alueen_osaamisen_hankkimistavat alueoh
        ON alue.id = alueoh.yhteisen_tutkinnon_osan_osa_alue_id
    WHERE alueoh.osaamisen_hankkimistapa_id BETWEEN
        (SELECT min(id) FROM batch) AND (SELECT max(id) FROM batch)
)
UPDATE osaamisen_hankkimistavat oht
SET hoks_id = mapping.hoks_id
FROM mapping
JOIN public.hoksit hoks ON hoks.id = mapping.hoks_id
WHERE oht.id = mapping.hankkimistapa_id
  AND oht.hoks_id IS NULL
  AND EXISTS (SELECT 1 FROM batch)
