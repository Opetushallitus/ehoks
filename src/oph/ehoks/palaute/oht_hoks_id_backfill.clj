(ns oph.ehoks.palaute.oht-hoks-id-backfill
  (:require [hugsql.core :as hugsql]
            [oph.ehoks.db :as db]))

(declare fill-hoks-ids!)
(hugsql/def-db-fns "oph/ehoks/db/sql/oht_hoks_id_backfill.sql")

(defn run-batch!
  "Fill HOKS IDs for one batch of OHT rows."
  [batch-size]
  (fill-hoks-ids! db/spec {:batch-size batch-size}))
