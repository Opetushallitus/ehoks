(ns oph.ehoks.palaute.oht-hoks-id-backfill
  (:require [clojure.java.jdbc :as jdbc]
            [hugsql.core :as hugsql]
            [oph.ehoks.db :as db]))

(declare get-cursor)
(declare next-batch-end)
(declare find-hoks-ids)
(declare fill-hoks-ids!)
(declare save-cursor!)
(hugsql/def-db-fns "oph/ehoks/db/sql/oht_hoks_id_backfill.sql")

(defn run-batch!
  "Fill one batch and save its cursor in the same transaction."
  [batch-size]
  (jdbc/with-db-transaction
    [tx db/spec]
    (let [last-id (:last-oht-id (get-cursor tx))
          first-id (if (nil? last-id) Integer/MIN_VALUE (inc (long last-id)))
          {:keys [batch-end]} (next-batch-end tx {:first-id first-id
                                                  :batch-size batch-size})]
      (when batch-end
        (let [batch {:first-id first-id :batch-end batch-end}
              mapping (find-hoks-ids tx batch)]
          (when (seq mapping)
            (fill-hoks-ids!
              tx {:pairs (mapv (juxt :oht-id :hoks-id) mapping)})))
        (save-cursor! tx {:last-oht-id batch-end})
        batch-end))))
