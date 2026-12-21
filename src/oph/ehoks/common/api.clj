(ns oph.ehoks.common.api
  (:require [compojure.api.exception :as c-ex]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [oph.ehoks.config :refer [config]]
            [oph.ehoks.hoks :as hoks]
            [oph.ehoks.external.cas :as cas]
            [oph.ehoks.external.connection :as conn]
            [oph.ehoks.external.koodisto :as koodisto]
            [oph.ehoks.external.koski :as koski]
            [oph.ehoks.external.oppijanumerorekisteri :as onr]
            [oph.ehoks.external.organisaatio :as organisaatio]
            [oph.ehoks.logging.access :refer [wrap-access-logger]]
            [oph.ehoks.logging.audit :as audit]
            [oph.ehoks.middleware :as middleware]
            [oph.ehoks.oppijaindex :as oi]
            [ring.middleware.session :as session]
            [ring.middleware.session.memory :as mem]
            [ring.util.http-response :as response])
  (:import [clojure.lang ExceptionInfo]))

(defn dissoc-schema-validation-handler!
  [e data req]
  (update (c-ex/request-validation-handler e data req)
          :body
          dissoc
          :schema))

(defn not-found-handler
  "Käsittelee tapauksen, jossa reittiä ei löydy."
  [_ __ ___]
  (response/not-found {:reason "Route not found"}))

(defn- path-segments [path] (remove empty? (str/split path #"/")))

(defn- join-segments [segments] (str "/" (str/join "/" segments)))

(defn- segment-matches?
  "Pohjan polkuparametri (esim. `:hoks-id`) täsmää mihin tahansa osaan."
  [segment template-segment]
  (or (= segment template-segment) (str/starts-with? template-segment ":")))

(defn- prefix-matches? [prefix template]
  (and (<= (count prefix) (count template))
       (every? true? (map segment-matches? prefix template))))

(defn children-of-longest-prefix
  "Etsii osoitteen `uri` pisimmän prefiksin, jonka alta löytyy vielä jokin
  reittipohja `templates`-listasta, ja palauttaa sen suorat lapset."
  [templates uri]
  (let [templates (mapv (comp vec path-segments) templates)
        prefixes-longest-first (->> (path-segments uri)
                                    (reductions conj [])
                                    reverse)]
    (some (fn [prefix]
            (let [child-depth (inc (count prefix))]
              (->> templates
                   (filter #(prefix-matches? prefix %)) ; Matching routes
                   (map #(join-segments (take child-depth %))) ; Children
                   (into (sorted-set))
                   seq)))
          prefixes-longest-first)))

(defn route-not-found-response
  "404-vastaus, jossa kerrotaan pyydettyä osoitetta lähellä olevat reitit."
  [templates request]
  (response/not-found
    {:reason "Route not found"
     :nearest-routes (children-of-longest-prefix templates (:uri request))}))

(defn route-not-found-handler
  "Handler api-reittien perään. Käyttää compojure-api:n pyyntöön
  injektoimaa reittitaulua."
  ([request]
    (route-not-found-response
      (-> request :compojure.api.request/paths :paths keys)
      request))
  ([request respond _]
    (respond (route-not-found-handler request))))

(defn unauthorized-handler
  "Käsittelee tapauksen, jossa ei (ole/saada tarkistettua) käyttöoikeuksia."
  [_ __ ___]
  (response/unauthorized {:reason "Unable to check access rights"}))

(defn custom-ex-handler
  "Returns an exception handler that will return with a response `resp`.
  By default, response body will be a map with a key `:error` and the value is
  the error message extracted from the exception object. A `custom-key` can be
  provided if `:error` isn't okay for any reason."
  ([resp]
    (custom-ex-handler resp nil))
  ([resp custom-key]
    (if custom-key
      (fn [^ExceptionInfo e _ _] (resp {custom-key (ex-message e)}))
      (fn [^ExceptionInfo e _ _] (resp {:error (ex-message e)})))))

(defn dependent-system-failure-handler
  "Reporting failed dependent systems."
  [^ExceptionInfo _ __ ___]
  (response/internal-server-error
    {:error (str "(transient?) failure in call to a linked system, "
                 "maybe downtime.  If this doesn't go away, contact "
                 "eHOKS support.")}))

(defn with-endpoint-logging
  "Tell which endpoint was called when the exception occurred"
  [handler]
  (fn [^Exception e data req]
    (log/error (.getName (.getClass e)) (:type data) "at endpoint"
               (:request-method req) (:uri req))
    (handler e data req)))

;; `bad-request` is currently the most commonly used response we want to return.
;; Opiskeluoikeus, oppija, and organisation information are prerequisites for
;; many request handlers (e.g., HOKS should always have an existing oppija and
;; opiskeluoikeus linked to it) so if the user provides an OID which doesn't
;; link to any existing entity, it's a bad request. Logging level in these cases
;; should be `:warn`. We don't need to do audit logging in this handler because
;; `audit/wrap-logger` is higher in the middleware stack than `wrap-exception`.
(def bad-request-handler
  (c-ex/with-logging (custom-ex-handler response/bad-request) :warn))

(def handlers
  "Map of custom exception handlers"
  {::c-ex/request-parsing                (audit/with-logging
                                           (c-ex/with-logging
                                             c-ex/request-parsing-handler
                                             :info))
   ::c-ex/request-validation             (c-ex/with-logging
                                           dissoc-schema-validation-handler!
                                           :info)
   ;; Do log response body validation errors, but don't give the user internal
   ;; server errors in response. We don't need to do audit logging here because
   ;; response validation exception thrown passes through `audit/wrap-logger`
   ;; middleware.
   ::c-ex/response-validation            (with-endpoint-logging
                                           (c-ex/with-logging
                                             c-ex/http-response-handler))

   ;; We don't need to do audit logging in the handlers below because
   ;; exceptions thrown go through `audit/wrap-logger` middleware.
   ::conn/http-request-error             (with-endpoint-logging
                                           (c-ex/with-logging
                                             dependent-system-failure-handler
                                             :error))
   ::koski/opiskeluoikeus-fetching-error (c-ex/with-logging
                                           (custom-ex-handler
                                             response/internal-server-error)
                                           :error)
   ::koski/koski-connection-error        (c-ex/with-logging
                                           (custom-ex-handler
                                             response/internal-server-error)
                                           :error)
   ::onr/oppija-fetching-error           (c-ex/with-logging
                                           (custom-ex-handler
                                             response/internal-server-error)
                                           :error)
   ::organisaatio/organisation-not-found bad-request-handler
   ::hoks/disallowed-update              bad-request-handler
   ::hoks/duplicate-yksiloiva-tunniste   bad-request-handler
   :opiskeluoikeus-already-exists        bad-request-handler
   ::koski/opiskeluoikeus-not-found      bad-request-handler
   ::onr/oppija-not-found                bad-request-handler
   ::oi/opiskeluoikeus-not-found         bad-request-handler
   ::oi/invalid-opiskeluoikeus           bad-request-handler
   :shared-link-validation-error         bad-request-handler
   :shared-link-expired                  (c-ex/with-logging
                                           (custom-ex-handler response/gone
                                                              :message)
                                           :warn)
   :shared-link-inactive                 (c-ex/with-logging
                                           (custom-ex-handler response/locked
                                                              :message)
                                           :warn)
   ::koodisto/code-element-not-found     not-found-handler
   ::cas/unauthorized                    unauthorized-handler

   ::c-ex/default                        c-ex/safe-handler})

(defn create-app
  "Creates application with given routes and session store.
   If store is nil memory store is being used."
  ([app-routes session-store]
    (-> app-routes
        (middleware/wrap-cache-control-no-cache)
        (session/wrap-session
          {:store (or session-store (mem/memory-store))
           :cookie-attrs {:max-age (:session-max-age config (* 60 60 4))
                          :secure true
                          :same-site :lax}})
        (wrap-access-logger)))
  ([app-routes] (create-app app-routes nil)))
