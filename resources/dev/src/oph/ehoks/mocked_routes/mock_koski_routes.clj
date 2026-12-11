(ns oph.ehoks.mocked-routes.mock-koski-routes
  (:require [cheshire.core :as cheshire]
            [clojure.java.io :as io]
            [oph.ehoks.mocked-routes.mock-gen :as mock-gen]
            [ring.util.http-response :as response]
            [compojure.core :refer [GET routes]]))

(defn- opiskeluoikeus-not-found []
  (assoc
    (mock-gen/json-response
      [{:key "notFound.opiskeluoikeuttaEiLöydyTaiEiOikeuksia"}])
    :status 404))

(def mock-routes
  (routes
    (GET "/koski/api/oppija/*" []
      (mock-gen/json-response-file
        "dev-routes/koski_api_oppija_1.2.246.562.24.44651722625.json"))

    (GET "/koski/api/ehoks/oppija/1.2.246.562.24.44651722625" []
      (-> (io/resource
            "dev-routes/koski_api_sure_oids_1.2.246.562.24.44651722625.json")
          slurp
          (cheshire/parse-string true)
          first
          (update :opiskeluoikeudet
                  (fn [opiskeluoikeudet]
                    (filterv
                      #(contains? #{"ammatillinenkoulutus" "tuva"}
                                  (get-in % [:tyyppi :koodiarvo]))
                      opiskeluoikeudet)))
          mock-gen/json-response))

    (GET "/koski/api/ehoks/oppija/:oid" []
      (response/not-found))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.76811932037" []
      (mock-gen/json-response-file
        "dev-routes/koski_api_opiskeluoikeus_1.2.246.562.15.76811932037.json"))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.60063016194" []
      (mock-gen/json-response-file
        "dev-routes/koski_api_opiskeluoikeus_1.2.246.562.15.60063016194.json"))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.57401181193" []
      (opiskeluoikeus-not-found))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.13312692646" []
      (opiskeluoikeus-not-found))

    (GET "/koski/api/ehoks/opiskeluoikeus/:oid" request
         (let [opiskeluoikeus-oid (get-in request [:params :oid])
               oppilaitos-oid
               (if
                 (or (.startsWith opiskeluoikeus-oid "1.2.246.562.15.76811932")
                     (.startsWith opiskeluoikeus-oid "1.2.246.562.15.76811942"))
                 "1.2.246.562.10.12424158689"
                 (mock-gen/generate-oppilaitos-oid))
               opiskeluoikeus-tyyppi
               (if (.startsWith opiskeluoikeus-oid "1.2.246.562.15.76811942")
                 {:koodiarvo "tuva"
                  :nimi
                  {:fi "Tutkintoon valmistava koulutus"
                   :sv "Grundläggande utbildning (inte på allvar)"}
                  :lyhytNimi {:fi "tutkintoon valmistava"}}
                 {:koodiarvo "ammatillinenkoulutus"
                  :nimi
                  {:fi "Ammatillinen koulutus"
                   :en "Vocational studies"}
                  :lyhytNimi {:fi "ammatillinen"}})
               tutkinto (mock-gen/generate-tutkinto)]
           (mock-gen/json-response
             {:oid opiskeluoikeus-oid
              :oppilaitos
              {:oid oppilaitos-oid
               :oppilaitosnumero
               {:koodiarvo "10076"
                :nimi
                {:fi "Testi-yliopisto"
                 :sv "Test-universitetet"
                 :en "Test University"}
                :lyhytNimi
                {:fi "Testi-yliopisto"
                 :sv "Test-universitetet"}
                :koodistoUri "oppilaitosnumero"
                :koodistoVersio 1}
               :nimi
               {:fi "Testi-yliopisto"
                :sv "Testi-universitetet"
                :en "Testi University"}
               :kotipaikka
               {:koodiarvo "091"
                :nimi {:fi "Helsinki", :sv "Helsingfors"}
                :koodistoUri "kunta"
                :koodistoVersio 2}}
              :koulutustoimija {}
              :tila
              {:opiskeluoikeusjaksot
               [{:alku "2018-11-15"
                 :tila
                 {:koodiarvo "lasna"
                  :nimi
                  {:fi "Läsnä"
                   :sv "Närvarande"
                   :en "present"}
                  :koodistoUri "koskiopiskeluoikeudentila"
                  :koodistoVersio 1}}]}
              :suoritukset
              [{:koulutusmoduuli
                {:tunniste
                 {:koodiarvo (str (rand-int 999999))
                  :nimi
                  {:fi tutkinto}}
                 :koodistoUri "koulutus"
                 :koodistoVersio 11}
                :perusteenDiaarinumero "77/011/2014"
                :perusteenNimi {:fi tutkinto}
                :koulutustyyppi
                {:koodiarvo "1"
                 :nimi
                 {:fi "Ammatillinen perustutkinto"
                  :sv "Yrkesinriktad grundexamen"
                  :en "Vocational upper secondary qualification"}
                 :lyhytNimi
                 {:fi "Ammatillinen perustutkinto"
                  :sv "Yrkesinriktad grundexamen"}
                 :koodistoUri "koulutustyyppi"
                 :koodistoVersio 2}
                :suoritustapa {}
                :toimipiste {:oid "1.2.246.562.10.47353291801"}
                :alkamispäivä "2016-08-05"
                :suorituskieli {}
                :osasuoritukset []
                :tyyppi {:koodiarvo "ammatillinentutkinto"}}]
              :tyyppi (assoc opiskeluoikeus-tyyppi
                             :koodistoUri "opiskeluoikeudentyyppi"
                             :koodistoVersio 1)
              :alkamispäivä "2018-11-15"})))))
