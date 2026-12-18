(ns oph.ehoks.external.handler
  (:require [compojure.api.sweet :as c-api]
            [compojure.api.core :refer [route-middleware]]
            [ring.util.http-response :as response]
            [schema.core :as s]
            [oph.ehoks.middleware :refer [wrap-authorize]]
            [oph.ehoks.external.schema :as schema]
            [oph.ehoks.external.utils :as utils]
            [oph.ehoks.restful :as rest]
            [oph.ehoks.external.eperusteet :as eperusteet]
            [oph.ehoks.external.koodisto :as koodisto]
            [oph.ehoks.external.koski :as koski]
            [oph.ehoks.config :refer [config]]))

(def routes
  "External handlerin reitit"
  (c-api/context "/external" []
    :header-params [caller-id :- s/Str]
    :tags ["external"]

    (c-api/GET "/eperusteet/" [:as request]
      :summary "Hakee perusteiden tietoja ePerusteet-palvelusta"
      :query-params [nimi :- String]
      :return (rest/response [schema/Peruste])
      (utils/with-timeout
        (:service-timeout-ms config)
        (-> (eperusteet/search-perusteet-info nimi)
            eperusteet/map-perusteet
            rest/ok)
        (response/internal-server-error {:error "Service timeout exceeded"})))

    (route-middleware
      [wrap-authorize]
      (c-api/GET "/koodistokoodi/:uri/:versio" []
        :summary (str "Hakee koodisto koodin tietoja Koodisto-palvelusta. "
                      "Vastauksen schema: KoodiVersio_Extended osoitteessa "
                      "https://virkailija.opintopolku.fi/koodisto-service/"
                      "swagger-ui/index.html")
        :path-params [uri :- s/Str, versio :- s/Int]
        :return (rest/response s/Any)
        (utils/with-timeout
          (:service-timeout-ms config)
          (-> (koodisto/get-koodi-versio uri versio)
              :body
              koodisto/filter-koodisto-values
              rest/ok)
          (response/internal-server-error {:error "Service timeout exceeded"})))

      (c-api/GET "/koski/oppija" [:as request]
        :summary (str "Hakee oppijan OID:n sekä ammatilliset ja "
                      "TUVA-opiskeluoikeudet Koski-palvelusta.")
        :return (rest/response s/Any)
        (utils/with-timeout
          (:service-timeout-ms config)
          (rest/with-not-found-handling
            (koski/get-student-info (get-in request [:session :user :oid])))
          (response/internal-server-error
            {:error "Service timeout exceeded"}))))))
