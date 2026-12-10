(ns oph.ehoks.external.http-client
  (:require [clj-http.client :as http]))

(defmacro with-mock-responses
  "Temporarily redefine the HTTP response functions while evaluating body."
  [[get-response post-response patch-response] & body]
  `(with-redefs [http/get ~get-response
                 http/post ~post-response
                 http/patch (or ~patch-response http/patch)]
     ~@body))
