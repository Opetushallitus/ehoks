(ns oph.ehoks.test-utils
  (:require [cheshire.core :as cheshire]
            [ring.mock.request :as mock]
            [clojure.test :refer [is]]
            [clojure.data :as d]
            [clojure.java.io :as j]
            [clojure.pprint :as p]
            [oph.ehoks.external.http-client :as client]
            [clj-http.client :as http]
            [oph.ehoks.external.cache :as cache]
            [oph.ehoks.db.db-operations.db-helpers :as db-ops]
            [oph.ehoks.db.migrations :as m]
            [oph.ehoks.db.dynamodb :as ddb]
            [taoensso.faraday :as far]
            [clojure.java.jdbc :as jdbc])
  (:import (java.net ConnectException)))

(def base-url "/ehoks-oppija-backend/api/v1/oppija/session")

(defn authenticate
  ([app oppija-oid]
    (client/with-mock-responses
      [(fn [^String url _]
         (cond
           (.endsWith url "/serviceValidate")
           {:status 200
            :body
            (str "<cas:serviceResponse"
                 "  xmlns:cas='http://www.yale.edu/tp/cas'>"
                 "<cas:authenticationSuccess><cas:user>ehoks</cas:user>"
                 "<cas:attributes>"
                 "<cas:roles>ROLE_APP_EHOKS_CRUD_1.2.246.562.10.12944436166"
                 "</cas:roles>"
                 "<cas:kayttajaTyyppi>VIRKAILIJA</cas:kayttajaTyyppi>"
                 "<cas:oidHenkilo>"
                 "1.2.246.562.24.11474338834"
                 "</cas:oidHenkilo>"
                 "<cas:longTermAuthenticationRequestTokenUsed>false"
                 "</cas:longTermAuthenticationRequestTokenUsed>"
                 "<cas:isFromNewLogin>false</cas:isFromNewLogin>"
                 "<cas:authenticationDate>2019-02-20T10:14:24.046+02:00"
                 "</cas:authenticationDate></cas:attributes>"
                 "</cas:authenticationSuccess></cas:serviceResponse>")}
           (.contains url "oppijanumerorekisteri-service")
           {:status 200
            :body {:oidHenkilo (or oppija-oid "1.2.246.562.24.44651722625")
                   :hetu "250103-5360"
                   :etunimet "Aarto Maurits"
                   :kutsumanimi "Aarto"
                   :sukunimi "Väisänen-perftest"}}))
       (fn [^String url _]
         (cond
           (.endsWith url "/v1/tickets")
           {:status 201
            :headers {"location" "http://test.ticket/1234"}}
           (= url "http://test.ticket/1234")
           {:status 200
            :body "ST-1234-testi"}))]
      (app (-> (mock/request :get (str base-url "/opintopolku/"))
               (mock/query-string {:ticket "ST-1234-testi"})))))
  ([app] (authenticate app nil)))

(defn get-auth-cookie
  ([app oppija-oid]
    (-> (authenticate app oppija-oid)
        (get-in [:headers "Set-Cookie"])
        (first)))
  ([app] (get-auth-cookie app nil)))

(defn with-authentication [app request]
  (let [cookie (get-auth-cookie app)]
    (app (mock/header request :cookie cookie))))

(defn with-authenticated-oid-multi [store oid app & requests]
  (let [cookie (get-auth-cookie app oid)]
    (swap! store assoc-in [(-> @store keys first) :user :oid] oid)
    (mapv
      (fn [request]
        (app (-> request
                 (mock/header :cookie cookie)
                 (mock/header "Caller-Id" "test"))))
      requests)))

(defn with-authenticated-oid [store oid app request]
  (first (with-authenticated-oid-multi store oid app request)))

(defn auth-functions [organisaatio-oid unmatched-fn]
  {:post (fn [^String url options]
           (cond
             (.endsWith url "/v1/tickets")
             {:status 201 :headers {"location" "http://test.ticket/1234"}}
             (= url "http://test.ticket/1234")
             {:status 200 :body "ST-1234-testi"}
             :else (unmatched-fn :post url options)))
   :get (fn [^String url options]
          (cond (.endsWith url "/serviceValidate")
                {:status 200
                 :body
                 (format
                   (str "<cas:serviceResponse"
                        "  xmlns:cas='http://www.yale.edu/tp/cas'>"
                        "<cas:authenticationSuccess>"
                        "<cas:user>ehoks-test</cas:user>"
                        "<cas:attributes>"
                        "<cas:roles>"
                        "ROLE_APP_EHOKS_CRUD_%s"
                        "</cas:roles>"
                        "<cas:kayttajaTyyppi>PALVELU</cas:kayttajaTyyppi>"
                        "<cas:oidHenkilo>"
                        "1.2.246.562.24.11474338834"
                        "</cas:oidHenkilo>"
                        "<cas:longTermAuthenticationRequestTokenUsed>false"
                        "</cas:longTermAuthenticationRequestTokenUsed>"
                        "<cas:isFromNewLogin>false</cas:isFromNewLogin>"
                        "<cas:authenticationDate>2019-02-20T10:14:24.046+02:00"
                        "</cas:authenticationDate></cas:attributes>"
                        "</cas:authenticationSuccess></cas:serviceResponse>")
                   organisaatio-oid)}
                (.endsWith url "/kayttooikeus-service/kayttooikeus/kayttaja")
                {:status 200
                 :body [{:oidHenkilo "1.2.246.562.24.11474338834"
                         :username "ehoks-test"
                         :kayttajaTyyppi "PALVELU"
                         :organisaatiot
                         [{:organisaatioOid organisaatio-oid
                           :kayttooikeudet [{:palvelu "EHOKS"
                                             :oikeus "CRUD"}]}]}]}
                (.endsWith
                  url (str "/api/" organisaatio-oid))
                {:status 200
                 :body {:oid organisaatio-oid :parentOidPath "|"}}
                :else (unmatched-fn :get url options)))})

(defmacro with-ticket-auth
  [[organisaatio-oid unmatched-fn] & body]
  `(let [responses# (auth-functions ~organisaatio-oid ~unmatched-fn)
         post-response# (:post responses#)
         get-response# (:get responses#)]
     (cache/clear-cache!)
     (with-redefs [http/post post-response#
                   http/get get-response#]
       ~@body)))

(defn opiskeluoikeus-10000000009
  [oppilaitos-oid]
  {:oid "1.2.246.562.15.10000000009"
   :tila {:opiskeluoikeusjaksot
          [{:alku "2010-01-01"
            :tila {:koodiarvo "lasna"
                   :nimi {:fi "Läsnä"}
                   :koodistoUri "koskiopiskeluoikeudentila"
                   :koodistoVersio 1}}]}
   :oppilaitos {:oid (or oppilaitos-oid "1.2.246.562.10.12944436166")}
   :koulutustoimija
   {:oid "1.2.246.562.10.346830761110"}
   :suoritukset [{:tyyppi        {:koodiarvo "ammatillinentutkinto"}
                  :suorituskieli {:koodiarvo "fi"}
                  :toimipiste {:oid "1.2.246.562.10.12345678903"}}]
   :tyyppi {:koodiarvo "ammatillinenkoulutus"}})

(defn opiskeluoikeus-60000000004
  [oppilaitos-oid]
  {:oid "1.2.246.562.15.60000000004"
   :tila {:opiskeluoikeusjaksot
          [{:alku "2010-12-01"
            :tila {:koodiarvo "eronnut"
                   :nimi {:fi "Eronnut"}
                   :koodistoUri "koskiopiskeluoikeudentila"
                   :koodistoVersio 1}}]}
   :oppilaitos {:oid (or oppilaitos-oid "1.2.246.562.10.12944436166")}
   :alkamispäivä "2010-10-01"
   :arvioituPäättymispäivä "2010-12-01"
   :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
   :tyyppi {:koodiarvo "ammatillinenkoulutus"}})

(defn opiskeluoikeus-60000000012
  [oppilaitos-oid]
  {:oid "1.2.246.562.15.60000000012"
   :tila {:opiskeluoikeusjaksot
          [{:alku "2025-01-01"
            :tila {:koodiarvo "lasna"
                   :nimi {:fi "Läsnä"}
                   :koodistoUri "koskiopiskeluoikeudentila"
                   :koodistoVersio 1}}]}
   :oppilaitos {:oid (or oppilaitos-oid "1.2.246.562.10.12944436166")}
   :alkamispäivä "2025-01-01"
   :arvioituPäättymispäivä "2025-12-01"
   :suoritukset []
   :tyyppi {:koodiarvo "lukiokoulutus"}})

(defn opiskeluoikeus-10000000017
  [oppilaitos-oid]
  {:oid "1.2.246.562.15.10000000017"
   :tyyppi {:koodiarvo "ammatillinenkoulutus"}
   :tila {:opiskeluoikeusjaksot
          [{:alku "2023-07-03"
            :tila {:koodiarvo "lasna"
                   :nimi {:fi "Läsnä"}
                   :koodistoUri "koskiopiskeluoikeudentila"
                   :koodistoVersio 1}}]}
   :oppilaitos {:oid (or oppilaitos-oid "1.2.246.562.10.12944436166")}
   :suoritukset [{:tyyppi {:koodiarvo "telma"}}]})

(defn with-service-ticket
  ([app request oppilaitos-oid]
    (with-redefs [http/post
                  (fn [^String url options]
                    (cond
                      (.endsWith url "/v1/tickets")
                      {:status 201
                       :headers {"location" "http://test.ticket/1234"}}
                      (= url "http://test.ticket/1234")
                      {:status 200
                       :body "ST-1234-testi"}
                      (.endsWith
                        url "/koski/api/sure/oids")
                      (let [oppija-oids
                            (set (cheshire/parse-string (:body options)))]
                        {:status 200
                         :body (concat
                                 (when (contains?
                                         oppija-oids
                                         "1.2.246.562.24.12312312322")
                                   [{:henkilö
                                     {:oid "1.2.246.562.24.12312312322"}
                                     :opiskeluoikeudet
                                     [(opiskeluoikeus-10000000009
                                        oppilaitos-oid)]}])
                                 (when (contains?
                                         oppija-oids
                                         "1.2.246.562.24.12312312319")
                                   [{:henkilö
                                     {:oid "1.2.246.562.24.12312312319"}
                                     :opiskeluoikeudet
                                     [(opiskeluoikeus-10000000009
                                        oppilaitos-oid)
                                      (opiskeluoikeus-60000000004
                                        oppilaitos-oid)
                                      (opiskeluoikeus-60000000012
                                        oppilaitos-oid)
                                      {:oid "1.2.246.562.15.20000000008"
                                       :oppilaitos {:oid (or oppilaitos-oid
                                                             (str "1.2.246.562."
                                                                  "10."
                                                                  "478613"
                                                                  "88602"))}
                                       :tyyppi
                                       {:koodiarvo "ammatillinenkoulutus"}}
                                      (opiskeluoikeus-10000000017
                                        oppilaitos-oid)
                                      {:oid "1.2.246.562.15.30000000007"
                                       :oppilaitos {:oid (or oppilaitos-oid
                                                             (str "1.2.246.562."
                                                                  "10."
                                                                  "129444"
                                                                  "36166"))}
                                       :suoritukset
                                       [{:tyyppi
                                         {:koodiarvo "tuvaperusopetus"}}]
                                       :tyyppi {:koodiarvo "tuva"}}]}])
                                 (when (contains?
                                         oppija-oids
                                         "1.2.246.562.24.44000000008")
                                   [{:henkilö
                                     {:oid "1.2.246.562.24.44000000008"}
                                     :opiskeluoikeudet
                                     [{:oid "1.2.246.562.15.76000000000"
                                       :oppilaitos
                                       {:oid "1.2.246.562.10.12000000005"
                                        :nimi {:fi "TestiFi"
                                               :sv "TestiSv"
                                               :en "TestiEn"}}
                                       :alkamispäivä "2020-03-12"}]}]))})))]
      (with-redefs [http/get
                    (fn [^String url _]
                      (cond (.endsWith url "/serviceValidate")
                            {:status 200
                             :body
                             (format
                               (str "<cas:serviceResponse"
                                    "  xmlns:cas='http://www.yale.edu/tp/cas'>"
                                    "<cas:authenticationSuccess>"
                                    "<cas:user>ehoks</cas:user>"
                                    "<cas:attributes>"
                                    "<cas:roles>ROLE_APP_EHOKS_CRUD_%s"
                                    "</cas:roles>"
                                    "<cas:kayttajaTyyppi>PALVELU"
                                    "</cas:kayttajaTyyppi>"
                                    "<cas:oidHenkilo>"
                                    "1.2.246.562.24.11474338834"
                                    "</cas:oidHenkilo>"
                                    "<cas:longTermAuthentication"
                                    "RequestTokenUsed>"
                                    "false"
                                    "</cas:longTermAuthentication"
                                    "RequestTokenUsed>"
                                    "<cas:isFromNewLogin>false"
                                    "</cas:isFromNewLogin>"
                                    "<cas:authenticationDate>"
                                    "2019-02-20T10:14:24.046+02:00"
                                    "</cas:authenticationDate></cas:attributes>"
                                    "</cas:authenticationSuccess>"
                                    "</cas:serviceResponse>")
                               (or oppilaitos-oid
                                   (str "1.2.246.562.10."
                                        "12944436166")))}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "10000000009"))
                            {:status 200
                             :body (opiskeluoikeus-10000000009 oppilaitos-oid)}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "10000000017"))
                            {:status 200
                             :body (opiskeluoikeus-10000000017 oppilaitos-oid)}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "20000000008"))
                            {:status 200
                             :body {:oid "1.2.246.562.15.20000000008"
                                    :oppilaitos {:oid (or oppilaitos-oid
                                                          (str "1.2.246.562.10."
                                                               "478613"
                                                               "88602"))}
                                    :tyyppi
                                    {:koodiarvo "ammatillinenkoulutus"}}}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "30000000007"))
                            {:status 200
                             :body {:oid "1.2.246.562.15.30000000007"
                                    :oppilaitos {:oid (or oppilaitos-oid
                                                          (str "1.2.246.562.10."
                                                               "129444"
                                                               "36166"))}
                                    :suoritukset
                                    [{:tyyppi {:koodiarvo "tuvaperusopetus"}}]
                                    :tyyppi {:koodiarvo "tuva"}}}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "40000000006"))
                            {:status 200
                             :body {:oid "1.2.246.562.15.40000000006"
                                    :tila {:opiskeluoikeusjaksot
                                           [{:alku "2023-10-01"
                                             :tila {:koodiarvo "lasna"
                                                    :nimi {:fi "Läsnä"}
                                                    :koodistoUri
                                                    "koskiopiskeluoikeudentila"
                                                    :koodistoVersio 1}}]}
                                    :oppilaitos {:oid (or oppilaitos-oid
                                                          (str "1.2.246.562."
                                                               "10."
                                                               "12944436166"))}
                                    :alkamispäivä "2023-10-01"
                                    :suoritukset
                                    [{:tyyppi
                                      {:koodiarvo "ammatillinentutkinto"}}]
                                    :tyyppi
                                    {:koodiarvo "ammatillinenkoulutus"}}}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "50000000005"))
                            {:status 200
                             :body {:oid "1.2.246.562.15.50000000005"
                                    :tila {:opiskeluoikeusjaksot
                                           [{:alku "2010-10-01"
                                             :tila {:koodiarvo "lasna"
                                                    :nimi {:fi "Läsnä"}
                                                    :koodistoUri
                                                    "koskiopiskeluoikeudentila"
                                                    :koodistoVersio 1}}]}
                                    :oppilaitos {:oid (or oppilaitos-oid
                                                          (str "1.2.246.562.10."
                                                               "129444"
                                                               "36166"))}
                                    :alkamispäivä "2010-10-01"
                                    :arvioituPäättymispäivä "2010-12-01"
                                    :suoritukset
                                    [{:tyyppi
                                      {:koodiarvo "ammatillinentutkinto"}}]
                                    :tyyppi
                                    {:koodiarvo "ammatillinenkoulutus"}}}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "60000000004"))
                            {:status 200
                             :body (opiskeluoikeus-60000000004 oppilaitos-oid)}
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "70000000003"))
                            (throw (new ConnectException "Koski on unessa"))
                            (.endsWith
                              url
                              (str "/koski/api/opiskeluoikeus/1.2.246.562.15."
                                   "60000000012"))
                            {:status 200
                             :body (opiskeluoikeus-60000000012 oppilaitos-oid)}
                            (.endsWith
                              url
                              "/kayttooikeus-service/kayttooikeus/kayttaja")
                            {:status 200
                             :body [{:oidHenkilo "1.2.246.562.24.11474338834"
                                     :username "ehoks-test"
                                     :kayttajaTyyppi "PALVELU"
                                     :organisaatiot
                                     [{:organisaatioOid (or oppilaitos-oid
                                                            (str "1.2.246.562."
                                                                 "10."
                                                                 "129444"
                                                                 "36166"))
                                       :kayttooikeudet [{:palvelu "EHOKS"
                                                         :oikeus "CRUD"}]}]}]}
                            (.endsWith
                              url "/api/1.2.246.562.10.12345678903")
                            {:status 200
                             :body {:oid           "1.2.246.562.10.12345678903"
                                    :parentOidPath "|"}}
                            (.endsWith
                              url "/api/1.2.246.562.10.47861388602")
                            {:status 200
                             :body {:oid           "1.2.246.562.10.47861388602"
                                    :parentOidPath "|"}}
                            (.endsWith
                              url "/api/1.2.246.562.10.12944436166")
                            {:status 200
                             :body {:oid           "1.2.246.562.10.12944436166"
                                    :parentOidPath
                                    "|1.2.246.562.10.00000000001|"}}
                            (> (.indexOf
                                 url
                                 "oppijanumerorekisteri-service/henkilo")
                               -1)
                            (let [oid (last (.split url "/"))]
                              (cond
                                (= oid "1.2.246.562.24.40404040406")
                                (throw (ex-info "Not found" {:status 404}))

                                (= oid "1.2.246.562.24.60606060604")
                                (throw (new ConnectException "splat"))

                                :else
                                {:status 200
                                 :body {:oidHenkilo oid
                                        :hetu "250103-5360"
                                        :etunimet "Tero Teuvo"
                                        :kutsumanimi "Tero"
                                        :sukunimi "Testaaja"}}))))]
        (let [result (app (-> request
                              (mock/header "Caller-Id" "test")
                              (mock/header "ticket" "ST-testitiketti")))]
          result))))
  ([app request]
    (with-service-ticket app request nil)))

(defn parse-body [body]
  (cheshire/parse-string (slurp body) true))

(defn eq-check [value expect]
  (when (not= value expect)
    (let [diff (d/diff value expect)]
      (when (seq (first diff))
        (println "Not expected:")
        (p/pprint (first diff)))
      (when (seq (second diff))
        (println "Missing:")
        (p/pprint (second diff))))))

(defmacro eq
  ([value expect msg]
    `(do (let [v# ~value
               e# ~expect]
           (eq-check v# e#)
           (is (= v# e# ~msg)))))
  ([value expect]
    `(do (let [v# ~value
               e# ~expect]
           (eq-check v# e#)
           (is (= v# e#))))))

(defn clear-db []
  (jdbc/execute!
    (db-ops/get-db-connection)
    (slurp (j/resource "oph/ehoks/empty_database.sql"))))

(defn migrate-database [f]
  (m/clean!)
  (m/migrate!)
  (f))

(defn empty-database-after-test [f]
  (f)
  (clear-db))

(defn clear-dynamodb! []
  (doseq [[table-id table] ddb/tables
          item (far/scan @ddb/faraday-opts @table
                         {:return (ddb/table-keys table-id)})]
    (far/delete-item @ddb/faraday-opts @table item)))

(defn empty-both-dbs-after-test [f]
  (f)
  (clear-db)
  (clear-dynamodb!))

(defn with-clean-database-and-clean-dynamodb [f]
  (m/clean!)
  (m/migrate!)
  (clear-dynamodb!)
  (f)
  (clear-dynamodb!))

(defmacro with-db [& body]
  `(do (do ~@body)
       (clear-db)))

(defn dissoc-module-ids [data]
  (if (coll? data)
    (if (map? data)
      (reduce (fn [res val]
                (conj res [(first val) (dissoc-module-ids (second val))]))
              {}
              (dissoc data :module-id))
      (map #(dissoc-module-ids %) data))
    data))

(defn wait-for
  [predicate timeout-ms]
  (let [wait-until (+ (System/currentTimeMillis) timeout-ms)
        result (atom false)]
    (while (and (false? @result)
                (< (System/currentTimeMillis) wait-until))
      (swap! result predicate))
    @result))

(defn mock-get-opiskeluoikeus-info-raw
  [_]
  {:koulutustoimija {:oid "1.2.3.4.5"}
   :tyyppi {:koodiarvo "ammatillinenkoulutus"}})

(defn mock-get-oppija-opiskeluoikeudet
  [_]
  [(mock-get-opiskeluoikeus-info-raw "1.2.246.562.15.10000000009")])
