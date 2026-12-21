(ns oph.ehoks.ehoks-app-test
  (:require [cheshire.core :as cheshire]
            [clojure.test :refer [deftest is testing]]
            [oph.ehoks.common.api :as common-api]
            [oph.ehoks.ehoks-app :as ehoks-app]
            [ring.mock.request :as mock]))

(deftest session-cookie-attributes
  (let [app (common-api/create-app
              (constantly {:status 200 :session {:user {:oid "test-user"}}}))
        [cookie] (get-in (app (mock/request :get "https://localhost/"))
                         [:headers "Set-Cookie"])]
    (is (re-find #"; Secure(?:;|$)" cookie))
    (is (re-find #"; SameSite=Lax(?:;|$)" cookie))))

(defn- get-not-found [uri]
  (let [response (ehoks-app/all-app-routes
                   (mock/body (mock/request :get uri) ""))]
    (is (= 404 (:status response)))
    (cheshire/parse-string (slurp (:body response)) true)))

(deftest not-found
  (testing "Unknown top level path suggests the backends."
    (let [body (get-not-found "/olematon")]
      (is (= "Route not found" (:reason body)))
      (is (= ["/ehoks-oppija-backend"
              "/ehoks-palaute-backend"
              "/ehoks-virkailija-backend"]
             (:nearest-routes body)))))
  (testing "Unknown path under a backend suggests that backend's routes."
    (let [body (get-not-found "/ehoks-palaute-backend/api/v1/olematon")]
      (is (= ["/ehoks-palaute-backend/api/v1/healthcheck"
              "/ehoks-palaute-backend/api/v1/opiskelijapalaute"
              "/ehoks-palaute-backend/api/v1/opiskelijapalaute:hoks-id"
              "/ehoks-palaute-backend/api/v1/tyoelamapalaute"]
             (:nearest-routes body))))))
