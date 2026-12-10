(ns oph.ehoks.palaute.scheduler
  (:require [chime.core :as chime]
            [clojure.tools.logging :as log]
            [oph.ehoks.utils :as util]
            [oph.ehoks.utils.date :as date]
            [oph.ehoks.palaute.initiation :as palaute]
            [oph.ehoks.palaute.lahetys :as lahetys]
            [oph.ehoks.palaute.oht-hoks-id-backfill :as oht-backfill]
            [oph.ehoks.palaute.vastaajatunnus :as vt])
  (:import (java.lang AutoCloseable)
           (java.time Period Duration)))

(defn daily-actions!
  "Run all palaute checks that need to be run on a daily basis."
  [_]
  (log/info "Commencing palaute daily actions.")
  (try
    true  ;; nothing at the moment
    (catch Exception e
      (log/error e "Unhandled exception in daily-actions!.")))
  (log/info "Done palaute daily actions.")
  true)

(defn hourly-actions!
  "Run all palaute checks that are to be run every hour."
  [_]
  (log/info "Commencing palaute hourly actions.")
  (try
    (log/info "Initialising palautteet for next batch of uninitialised HOKSes.")
    (let [result (util/with-timeout
                   (* 45 60 1000)
                   #(palaute/reinit-palautteet-for-uninitiated-hokses! 300))]
      (log/info "reinit-palautteet-for-uninitiated-hokses!: ended with result"
                result))
    (catch Exception e
      (log/error e "Unhandled exception in hourly-actions!.")))
  (log/info "Done palaute hourly actions.")
  true)

(defn lahetysaika-hourly-actions!
  [_]
  (log/info "Commencing palaute hourly actions (only during sending hours).")
  (try
    (log/info "Handling palautteet that we should send messages for.")
    (let [result (lahetys/handle-unsent-palautteet!
                   ["aloittaneet" "valmistuneet" "osia_suorittaneet"])]
      (log/info "handle-unsent-palautteet!: ended with result"
                result))
    (catch Exception e
      (log/error e "Unhandled exception in handle-unsent-palautteet!")))
  true)

(defn as-often-as-possible-actions!
  "Run all actions that should be taken as often as possible."
  [_]
  (try
    (log/info (str "Handling palautteet that have reached "
                   "their heratepvm."))
    (let [result (vt/handle-palautteet-waiting-for-heratepvm!
                   ["aloittaneet" "valmistuneet" "osia_suorittaneet"
                    "tyopaikkajakson_suorittaneet"])]
      (log/info "handle-palautteet-waiting-for-heratepvm!: ended with result"
                result))
    (catch Exception e
      (log/error e (str "Unhandled exception in "
                        "handle-palautteet-waiting-for-heratepvm!"))))
  (try
    (log/info "Handling viestit whose sending status is unknown.")
    (let [result (lahetys/handle-palautteet-waiting-for-sending-status!)]
      (log/info "handle-palautteet-waiting-for-sending-status!: ended with"
                "result" result))
    (catch Exception e
      (log/error e "Unhandled exception in"
                 "handle-palautteet-waiting-for-sending-status!")))
  (log/info "Done palaute continuous actions.")
  true)

(defn steady-background-actions!
  "Fill HOKS IDs for one batch of OHT rows."
  [_]
  (try
    (let [result (oht-backfill/run-batch! 20000)]
      (log/info "OHT hoks_id backfill batch ended with result" result))
    (catch Exception e
      (log/error e "Unhandled exception in OHT hoks_id backfill.")))
  true)

(def schedules
  [{:start (date/time->instant 6 0 0) :period (Period/ofDays 1)
    :action daily-actions!}

   {:start (date/time->instant 1 15 0) :period (Duration/ofHours 1)
    :action hourly-actions!}

   {:start (date/time->instant 1 0 0) :period (Duration/ofHours 1)
    :filter date/palaute-lahetysaika?
    :action lahetysaika-hourly-actions!}

   {:start (date/time->instant 0 3 0) :period (Duration/ofMinutes 5)
    :action as-often-as-possible-actions!}

   {:start (date/time->instant 0 0 30) :period (Duration/ofMinutes 5)
    :action steady-background-actions!}])

(defn run-scheduler!
  "Run a given action periodically starting at start-time and repeating
  at rate. Skip times preceding scheduler startup."
  ^AutoCloseable [action start-time rate filter-fn]
  (log/info "Starting palaute scheduler with start time" start-time
            "and rate" rate)
  (let [scheduler
        (chime/chime-at
          (cond->> (chime/without-past-times
                     (chime/periodic-seq start-time rate))
            filter-fn (filter filter-fn))
          action
          {:on-finished (fn [] (log/info "Palaute scheduler stopped."))
           :error-handler (fn [e]
                            (log/error e "Error in scheduler")
                            true)})]
    (.addShutdownHook
      (Runtime/getRuntime)
      (Thread. (fn []
                 (log/info "Stopping palaute scheduler.")
                 (.close scheduler))))))

(defn run-schedulers!
  "Run all schedulers used by palaute-backend, possibly overriding
  the timing."
  [& [override-start override-rate]]
  (doseq [{:keys [action start period filter]} schedules]
    (run-scheduler!
      action (or override-start start) (or override-rate period) filter)))
