(ns oph.ehoks.oppija.oppija-external-test
  (:require [clojure.test :as t]
            [clj-http.client :as client]
            [oph.ehoks.external.http-client :refer [with-mock-responses]]
            [oph.ehoks.test-utils :as test-utils]
            [oph.ehoks.oppija.handler :as handler]
            [oph.ehoks.common.api :as common-api]
            [ring.mock.request :as mock]
            [oph.ehoks.session-store :refer [test-session-store]])
  (:import (java.net ConnectException)))

(def base-url "/ehoks-oppija-backend/api/v1/oppija/external")
(def base-url-2 "/ehoks-oppija-backend/api/v1/external")
(def ^:private oppija-oid "1.2.246.562.24.12312312319")

(defn- mock-authenticated [request]
  (let [store (atom {})
        app (common-api/create-app
              handler/app-routes (test-session-store store))]
    (test-utils/with-authenticated-oid
      store
      oppija-oid
      app
      request)))

(t/deftest koski-oppija-test
  (let [request (mock/request :get (str base-url-2 "/koski/oppija"))]
    (t/testing "Returns the eHOKS learner response"
      (let [oppija {:henkilö {:oid oppija-oid} :opiskeluoikeudet []}]
        (with-mock-responses
          [(fn [^String url _]
             (t/is (.endsWith url (str "/koski/api/ehoks/oppija/" oppija-oid)))
             {:status 200 :body oppija})]
          (let [resp (mock-authenticated request)
                body (test-utils/parse-body (:body resp))]
            (t/is (= 200 (:status resp)))
            (t/is (= oppija (:data body)))))))
    (t/testing "Returns 404 for a learner missing from Koski"
      (with-mock-responses
        [(fn [_ _] (throw (ex-info "Oppija not found" {:status 404})))]
        (t/is (= 404 (:status (mock-authenticated request))))))
    (t/testing "Reports a Koski connection error"
      (with-mock-responses
        [(fn [_ _] (throw (ConnectException. "Ei toimi")))]
        (let [resp (mock-authenticated request)
              body (test-utils/parse-body (:body resp))]
          (t/is (= 500 (:status resp)))
          (t/is (re-find #"failure in call to a linked system"
                         (:error body))))))))

(t/deftest koodisto-response-handling-test
  (t/testing "Querying non-existing koodisto values returns not found"
    (with-redefs [client/get
                  (fn [^String url _]
                    (cond
                      (.endsWith
                        url
                        "/rest/codeelement/latest/ammatillisenoppiaineet_VVTL")
                      {:status 500
                       :body "error.codeelement.not.found"}))]
      (let [response (mock-authenticated
                       (mock/request
                         :get
                         (format "%s/%s/%s"
                                 base-url
                                 "koodisto"
                                 "ammatillisenoppiaineet_VVTL")))
            body (test-utils/parse-body (:body response))]
        (t/is (= 200 (:status response)))
        (t/is (= "error.codeelement.not.found" (:data body)))))))
