(ns bloodfeud.tactics.probe
  "Feasibility test C0.1: proves the Clojure runtime and an AOT-compiled namespace load inside the mod, on both
  loaders, without compiling anything at run time. Called by /bloodfeud bridge clojure through ClojureProbe.")

(set! *warn-on-reflection* true)

(defn report
  "A line about the runtime this namespace runs in, and a small piece of symbolic work (a rule firing over facts)."
  ^String []
  (let [rules [{:name "outmatched" :when #(< (:strength %) (* 0.6 (:threat %))) :then :retreat}
               {:name "press" :when (constantly true) :then :assault}]
        facts {:strength 3.0 :threat 10.0}
        fired (first (filter #((:when %) facts) rules))]
    (str "clojure=" (clojure-version)
         " rule=" (:name fired) " -> " (name (:then fired)))))
