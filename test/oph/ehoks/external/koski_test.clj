(ns oph.ehoks.external.koski-test
  (:require [clojure.test :refer [deftest is testing]]
            [oph.ehoks.external.http-client :as client]
            [oph.ehoks.external.koski :as k])
  (:import (clojure.lang ExceptionInfo)
           (java.net ConnectException UnknownHostException)))

(defn mock-get-opiskeluoikeus-raw
  [oid]
  (case oid
    "1.2.246.562.15.10000000009"
    {:oid "1.2.246.562.15.10000000009"
     :oppilaitos {:oid "1.2.246.562.10.12944436166"}
     :tyyppi {:koodiarvo "ammatillinenkoulutus"}
     :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
     :koulutustoimija {:oid "1.2.246.562.10.10000000009"}}
    "1.246.562.15.12345678911" {}
    "1.246.562.15.12345678910"
    (throw (ex-info
             "Bad request"
             {:status 400
              :body   "[{\"key\": \"badRequest.format.number\"}]"}))
    "1.2.246.562.15.12345678903" {}
    "1.2.246.562.15.23456789017"
    {:tyyppi {:koodiarvo "ammatillinenkoulutus"}
     :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
     :koulutustoimija {:oid "1.2.246.562.10.23456789017"}}
    "1.2.246.562.15.34567890123"
    {:tyyppi {:koodiarvo "ammatillinenkoulutus"}
     :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
     :koulutustoimija {:oid "1.2.246.562.10.34567890123"}}
    (->> {:status 404
          :body (str "[{\"key\": \"notFound.opiskeluoikeutta"
                     "EiLöydyTaiEiOikeuksia\"}]")}
         (ex-info "Asd")
         (throw))))

(defn mock-get-oppija-opiskeluoikeudet
  "Mock function that returns a list of opiskeluoikeudet for an oppija-oid.
  This is used to support the new check in add-opiskeluoikeus! that validates
  the opiskeluoikeus belongs to the oppija."
  [oppija-oid]
  (case oppija-oid
    "1.2.246.562.24.12312312319"
    [(mock-get-opiskeluoikeus-raw "1.2.246.562.15.10000000009")
     {:oid "1.2.246.562.15.57401181193"
      :oppilaitos {:oid "1.2.246.562.10.12944436166"}
      :tyyppi {:koodiarvo "ammatillinenkoulutus"}
      :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
      :koulutustoimija {:oid "1.2.246.562.10.10000000009"}}
     {:oid "1.2.246.562.15.20000000008"
      :oppilaitos {:oid "1.2.246.562.10.12944436166"}
      :tyyppi {:koodiarvo "ammatillinenkoulutus"}
      :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
      :koulutustoimija {:oid "1.2.246.562.10.10000000009"}}
     {:oid "1.2.246.562.15.30000000007"
      :oppilaitos {:oid "1.2.246.562.10.12944436166"}
      :tyyppi {:koodiarvo "tuva"}
      :suoritukset [{:tyyppi {:koodiarvo "ammatillinentutkinto"}}]
      :koulutustoimija {:oid "1.2.246.562.10.10000000009"}}]
    ;; default
    []))

(defn mock-http-client-get
  [_ __]
  (throw (new ConnectException "Connection timed out")))

(deftest test-get-opiskeluoikeus!
  (client/with-mock-responses [mock-http-client-get]
                              (testing "Throws when no connection could be made."
                                (is (thrown-with-msg?
                                      ExceptionInfo
                                      #"Error while contacting Koski:"
                                      (k/get-opiskeluoikeus! "1.2.246.562.15.34567890126")))))
  (with-redefs [k/get-opiskeluoikeus-info-raw mock-get-opiskeluoikeus-raw]
    (testing "The function returns opiskeluoikeus when found"
      (is (some? (k/get-opiskeluoikeus! "1.246.562.15.12345678911"))))
    (testing "The function returns `nil` when opiskeluoikeus is not found."
      (is (nil? (k/get-opiskeluoikeus! "1.246.562.15.40440440440"))))
    (testing "The function throws on exceptional status codes."
      (is (thrown-with-msg?
            ExceptionInfo
            #"Error while fetching opiskeluoikeus `[0-9.]*` from Koski"
            (k/get-opiskeluoikeus! "1.246.562.15.12345678910"))))))

(deftest test-get-existing-opiskeluoikeus!
  (with-redefs [k/get-opiskeluoikeus-info-raw mock-get-opiskeluoikeus-raw]
    (testing "The function returns opiskeluoikeus when found"
      (is (some? (k/get-opiskeluoikeus! "1.246.562.15.12345678911"))))
    (testing "The function throws when opiskeluoikeus is not found."
      (is (thrown-with-msg? ExceptionInfo
                            #"Opiskeluoikeus `testi` not found in Koski"
                            (k/get-existing-opiskeluoikeus! "testi"))))
    (testing "The function throws on exceptional status codes."
      (is (thrown-with-msg?
            ExceptionInfo
            (re-pattern
              (str "Error while fetching opiskeluoikeus "
                   "`1.246.562.15.12345678910` from Koski. Got response with "
                   "HTTP status 400 and Koski-virhekoodi "
                   "`badRequest.format.number`."))
            (k/get-opiskeluoikeus! "1.246.562.15.12345678910"))))))

(deftest test-get-oppija-opiskeluoikeudet
  (testing "Returns all opiskeluoikeudet from the master oppija response"
    (let [oppija-oid "1.2.246.562.24.51659804532"
          master-oid "1.2.246.562.24.51659804531"
          opiskeluoikeudet
          [{:oid "1.2.246.562.15.55003456345"
            :oppilaitos {:oid "1.2.246.562.10.12944436166"}}
           {:oid "1.2.246.562.15.55003456346"
            :oppilaitos {:oid "1.2.246.562.10.12944436166"}}]]
      (client/with-mock-responses
        [(fn [^String url _]
           (is (.endsWith url (str "/koski/api/ehoks/oppija/" oppija-oid)))
           {:status 200
            :body {:henkilö {:oid master-oid}
                   :opiskeluoikeudet opiskeluoikeudet}})]
        (is (= opiskeluoikeudet
               (k/get-oppija-opiskeluoikeudet oppija-oid)))))))

(deftest test-get-oppija-opiskeluoikeudet-without-rights
  (testing "A missing oppija returns nil"
    (client/with-mock-responses
      [(fn [_ _]
         (throw (ex-info "Oppija not found in Koski" {:status 404})))]
      (is (nil? (k/get-oppija-opiskeluoikeudet "1.2.246.562.24.51659804541")))))
  (testing "An oppija without vocational or TUVA rights returns an empty list"
    (let [oppija-oid "1.2.246.562.24.51659804554"]
      (client/with-mock-responses
        [(fn [_ _]
           {:status 200
            :body {:henkilö {:oid oppija-oid}
                   :opiskeluoikeudet []}})]
        (is (= [] (k/get-oppija-opiskeluoikeudet oppija-oid)))))))

(deftest test-failing-get-oppija-opiskeluoikeudet
  (testing "Failing call for opiskeluoikeudet for oppija"
    (let [oppija-oid "1.2.246.562.24.51659804539"]
      (client/with-mock-responses
        [(fn [^String url _]
           (is (.endsWith url (str "/koski/api/ehoks/oppija/" oppija-oid)))
           (throw (new UnknownHostException "ei löydy")))]
        (is (thrown-with-msg?
              ExceptionInfo
              #"Error while contacting Koski:"
              (k/get-oppija-opiskeluoikeudet oppija-oid)))))))

(deftest test-virhekoodi
  (testing "Can parse Koski-specific virhekoodi."
    (is (= (k/virhekoodi
             (ex-info
               "Something something..."
               {:body (str "[{\"key\":\"notFound.opiskeluoikeutta"
                           "EiLöydyTaiEiOikeuksia\",\"message\":"
                           "\"Opiskeluoikeutta ei löydy annetulla oid:llä tai "
                           "käyttäjällä ei ole siihen oikeuksia\"}]")}))
           "notFound.opiskeluoikeuttaEiLöydyTaiEiOikeuksia")))
  (testing "`nil` is returned if virhekoodi cannot be parsed."
    (is (nil? (k/virhekoodi (ex-info "Something something..."
                                     {:body "Not valid JSON"}))))))
