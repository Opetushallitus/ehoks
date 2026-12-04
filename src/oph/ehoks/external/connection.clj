(ns oph.ehoks.external.connection
  (:require [oph.ehoks.config :refer [config]]
            [clj-http.client :as client]))

(def get-client-fn
  (some-fn {:delete (fn [url options] (client/delete url options))
            :get (fn [url options] (client/get url options))
            :post (fn [url options] (client/post url options))
            :patch (fn [url options] (client/patch url options))}
           #(throw (ex-info "Unsupported method" {:method %}))))

(defn with-api-headers
  "Perform request with API headers (OPH Caller ID) and error handling with
   logging."
  [{method :method options :options url :url}]
  (try
    (let [client-method-fn (get-client-fn method)]
      (client-method-fn url
                        (-> options
                            (assoc-in [:headers "Caller-Id"]
                                      (:client-sub-system-code config))
                            (assoc-in [:headers "CSRF"]
                                      (:client-sub-system-code config))
                            (assoc-in [:cookies "CSRF"]
                                      {:value (:client-sub-system-code config)
                                       :path "/"})
                            (assoc :debug (:debug config false))
                            (assoc :cookie-policy :standard))))
    (catch Exception e
      (throw (ex-info (format "HTTP request error: %s" (.getMessage e))
                      (merge
                        (ex-data e)
                        {:exception-class (.getClass e)
                         :message (.getMessage e)
                         :type ::http-request-error
                         :log-data {:method method
                                    :url url
                                    :query-params (:query-params options)}})
                      e)))))
