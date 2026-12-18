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

(def ^:private ehoks-oppija
  (-> (io/resource
        "dev-routes/koski_api_ehoks_oppija_1.2.246.562.24.44651722625.json")
      slurp
      (cheshire/parse-string true)))

(def mock-routes
  (routes
    (GET "/koski/api/ehoks/oppija/1.2.246.562.24.44651722625" []
      (mock-gen/json-response ehoks-oppija))

    (GET "/koski/api/ehoks/oppija/:oid" []
      (response/not-found))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.76811932037" []
      (mock-gen/json-response-file
        "dev-routes/koski_api_opiskeluoikeus_1.2.246.562.15.76811932037.json"))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.57401181193" []
      (opiskeluoikeus-not-found))

    (GET "/koski/api/ehoks/opiskeluoikeus/1.2.246.562.15.13312692646" []
      (opiskeluoikeus-not-found))

    (GET "/koski/api/ehoks/opiskeluoikeus/:oid" [oid]
      (when-let [opiskeluoikeus
                 (some #(when (= oid (:oid %)) %)
                       (:opiskeluoikeudet ehoks-oppija))]
        (mock-gen/json-response opiskeluoikeus)))

    (GET "/koski/api/ehoks/opiskeluoikeus/:oid" request
         (let [opiskeluoikeus-oid (get-in request [:params :oid])
               tuva? (.startsWith opiskeluoikeus-oid "1.2.246.562.15.76811942")
               oppilaitos-oid
               (if (or tuva?
                       (.startsWith opiskeluoikeus-oid "1.2.246.562.15.76811932"))
                 "1.2.246.562.10.12424158689"
                 (mock-gen/generate-oppilaitos-oid))
               koulutuksen-nimi (if tuva?
                                  "Tutkintokoulutukseen valmentava koulutus"
                                  (mock-gen/generate-tutkinto))]
           (mock-gen/json-response
             {:oid opiskeluoikeus-oid
              :oppilaitos
              {:oid oppilaitos-oid
               :nimi
               {:fi "Testi-yliopisto"
                :sv "Testi-universitetet"
                :en "Testi University"}}
              :tila
              {:opiskeluoikeusjaksot
               [{:alku "2018-11-15"
                 :tila {:koodiarvo "lasna"}
                 :opintojenRahoitus {:koodiarvo "1"}}]}
              :suoritukset
              [{:tyyppi {:koodiarvo (if tuva?
                                    "tuvakoulutuksensuoritus"
                                    "ammatillinentutkinto")}
                :koulutusmoduuli
                {:tunniste
                 {:koodiarvo (if tuva? "999908" (str (rand-int 999999)))
                  :nimi {:fi koulutuksen-nimi}}
                 :perusteenDiaarinumero (if tuva?
                                         "OPH-1488-2021"
                                         "77/011/2014")}
                :toimipiste {:oid "1.2.246.562.10.47353291801"}
                :suorituskieli {:koodiarvo "FI"}}]
              :tyyppi {:koodiarvo (if tuva? "tuva" "ammatillinenkoulutus")}
              :alkamispäivä "2018-11-15"})))))
