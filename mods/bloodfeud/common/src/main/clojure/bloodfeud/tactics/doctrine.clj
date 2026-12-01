(ns bloodfeud.tactics.doctrine
  "The war room of feasibility test C0, written as a symbolic system: the doctrine of mods/bloodfeud/TACTICS.md is
  data (rule tables for the general and for the band leaders), a small fact engine derives facts from the immutable
  Field, and the first rule whose :when holds fires; its :name is the order's or plan's `why`.

  The Java reference is DoctrineCommander; CommanderEquivalenceTest holds the two to the same plans and orders.
  Everything here is immutable and every random draw comes from a java.util.Random made per unit, so the commander
  is deterministic and thread-safe (the leaders of all bands can run at once on other threads)."
  (:require [clojure.string :as str])
  (:import (io.github.pirut.bloodfeud.feud.tactics Commander Field Field$Enemy Field$Band Field$Unit
                                                   Field$BandPlan Field$Order Field$Role Field$Plan Field$Act
                                                   Field$Weapon)
           (java.util List Random)))

(set! *warn-on-reflection* true)

;; =================================================================================================================
;; The doctrine's numbers (TACTICS.md, "Strength")

(def weapon-factor {:MELEE 1.0 :BOW 1.2 :FIRE 1.4})

(def role-weight {:SHIELD 1.2 :MELEE 1.0 :ARCHER 0.9 :SCOUT 0.5})

(def ^:const golden
  "0x9E3779B97F4A7C15 as a signed long: the jitter's per-unit seed mixer."
  -7046029254386353131)

;; The Java enums seen as keywords, so the rules can speak in plain symbols.
(def ^:private role-kws (mapv #(keyword (.name ^Field$Role %)) (Field$Role/values)))
(def ^:private weapon-kws (mapv #(keyword (.name ^Field$Weapon %)) (Field$Weapon/values)))

(defn- role-kw [^Field$Role r] (nth role-kws (.ordinal r)))
(defn- weapon-kw [^Field$Weapon w] (nth weapon-kws (.ordinal w)))

;; =================================================================================================================
;; The rules, as data

(def general-rules
  "TACTICS.md, the general: one plan per band; the first rule that holds decides, and its name is the plan's why.
  Each :when is a predicate over the band's facts (see band-facts)."
  [{:name "broken"        :when (fn [f] (< (:morale f) 0.25))                         :then :RETREAT}
   {:name "outmatched"    :when (fn [f] (< (:total-strength f) (* 0.6 (:threat f))))  :then :RETREAT}
   {:name "sheltered-foe" :when (fn [f] (and (:foe-sheltered? f) (>= (:archers f) 2))) :then :SIEGE}
   {:name "night-ambush"  :when (fn [f] (and (:night? f)
                                             (> (:dist f) 48.0)
                                             (identical? :BOW (:foe-weapon f))))      :then :AMBUSH}
   {:name "far-harass"    :when (fn [f] (and (> (:dist f) 64.0) (>= (:archer-share f) 0.3)))
                                                                                       :then :HARASS}
   {:name "press"         :when (constantly true)                                     :then :ASSAULT}])

(defn- role= [role] (fn [f] (identical? role (:role f))))
(def ^:private odd-index (fn [f] (odd? (:i f))))
(def ^:private anyone (constantly true))

(defn- per-role
  "One rule per role in `roles`, named <prefix>-<role in lower case>, all with the same :then."
  [prefix roles then]
  (mapv (fn [r] {:name (str prefix "-" (str/lower-case (name r))) :when (role= r) :then then}) roles))

;; Points a rule can send a unit to (:to), resolved by `point-fn`:
;;   [:retreat d]     band centre - d × u               (u: unit vector from the band centre to the enemy)
;;   [:toward-foe d]  band centre + d × u
;;   [:ring r]        enemy + r × (cos a, sin a), a = 2π i / n + band.id × 0.7
;;   [:side s r]      enemy - r × u + side × s × p, side +1 for even i and -1 for odd i, p = (-u.z, u.x)
;;   [:grid]          band centre + (2 (i mod 5) - 4, (2 ⌊i/5⌋) mod 10 - 4)

(def leader-preamble
  "Rules every leader checks before the plan's own, except under the plans in :except."
  [{:name "wounded" :except #{:AMBUSH} :when (fn [f] (< (:health f) 0.25)) :then {:act :FALL_BACK :to [:retreat 24]}}])

(def leader-rules
  "TACTICS.md, a leader: per plan, the rules that turn it into one order per unit (first rule that holds)."
  {:RETREAT [{:name "retreat" :when anyone :then {:act :FALL_BACK :to [:retreat 24]}}]

   :SIEGE   [{:name "siege-shield" :when (role= :SHIELD) :then {:act :SHIELD_WALL :to [:ring 12]}}
             {:name "siege-archer" :when (role= :ARCHER) :then {:act :FIRE :to [:ring 20]}}
             {:name "siege-melee"  :when (role= :MELEE)  :then {:act :HOLD :to [:ring 16]}}
             {:name "siege-scout"  :when (role= :SCOUT)  :then {:act :SCOUT :to [:ring 32]}}]

   :AMBUSH  (into [{:name "ambush-scout" :when (role= :SCOUT) :then {:act :SCOUT :to [:toward-foe 16]}}]
                  (per-role "ambush" [:SHIELD :MELEE :ARCHER] {:act :HOLD :to [:grid]}))

   :HARASS  (into [{:name "harass-archer" :when (role= :ARCHER) :then {:act :FIRE :to [:ring 24]}}]
                  (per-role "harass" [:SHIELD :MELEE :SCOUT] {:act :HOLD :to [:ring 30]}))

   :ASSAULT [{:name "assault-shield" :when (role= :SHIELD) :then {:act :ADVANCE :to [:ring 3]}}
             {:name "assault-melee"  :when (every-pred (role= :MELEE) odd-index) :then {:act :FLANK :to [:side 8 4]}}
             {:name "assault-melee"  :when (role= :MELEE) :then {:act :ADVANCE :to [:ring 3]}}
             {:name "assault-archer" :when (role= :ARCHER) :then {:act :FIRE :to [:ring 16]}}
             {:name "assault-scout"  :when (role= :SCOUT) :then {:act :FLANK :to [:side 16 4]}}]})

;; =================================================================================================================
;; The engine

(defn fire
  "The first rule of `rules` whose :when holds for `facts`, or nil."
  [rules facts]
  (reduce (fn [_ rule] (when ((:when rule) facts) (reduced rule))) nil rules))

;; ---- facts -------------------------------------------------------------------------------------------------------

;; What the general knows of one band (a record: a map with fast keyword lookup).
(defrecord BandFacts [morale archers units archer-share dist night? foe-sheltered? foe-weapon threat total-strength])

;; What a leader knows of one unit.
(defrecord UnitFacts [role i health])

(defn threat
  "10 × health × weaponFactor × (sheltered ? 1.5 : 1) × (elevated ? 1.3 : 1)"
  ^double [^Field$Enemy e]
  (* 10.0 (.health e) (double (weapon-factor (weapon-kw (.weapon e))))
     (if (.sheltered e) 1.5 1.0) (if (.elevated e) 1.3 1.0)))

(defn band-strength
  "morale × Σ unit.health × roleWeight (summed in unit order)"
  ^double [^Field$Band b]
  (let [^List units (.units b)
        n (.size units)]
    (loop [i 0, sum 0.0]
      (if (< i n)
        (let [^Field$Unit u (.get units i)]
          (recur (inc i) (+ sum (* (.health u) (double (role-weight (role-kw (.role u))))))))
        (* (.morale b) sum)))))

(defn- tally ^long [pred ^List xs]
  (let [n (.size xs)]
    (loop [i 0, c 0] (if (< i n) (recur (inc i) (if (pred (.get xs i)) (inc c) c)) c))))

(defn- archer? [^Field$Unit u] (identical? Field$Role/ARCHER (.role u)))

(defn- world-facts
  "Facts about the whole field, shared by every band."
  [^Field field]
  (let [e (.enemy field)
        ^List bands (.bands field)]
    {:enemy          e
     :night?         (.night field)
     :foe-sheltered? (.sheltered e)
     :foe-weapon     (weapon-kw (.weapon e))
     :threat         (threat e)
     :total-strength (loop [i 0, total 0.0]
                       (if (< i (.size bands))
                         (recur (inc i) (+ total (band-strength (.get bands i))))
                         total))}))

(defn band-facts
  "The general's facts about band `b`, given the field's `world` facts."
  [world ^Field$Band b]
  (let [^Field$Enemy e (:enemy world)
        units (.units b)
        n (.size units)
        archers (tally archer? units)]
    (->BandFacts (.morale b)
                 archers
                 n
                 (if (zero? n) 0.0 (/ (double archers) (double n)))
                 (Math/hypot (- (.x b) (.x e)) (- (.z b) (.z e)))
                 (:night? world)
                 (:foe-sheltered? world)
                 (:foe-weapon world)
                 (:threat world)
                 (:total-strength world))))

;; ---- geometry ----------------------------------------------------------------------------------------------------

;; One band's frame: centre, enemy, unit vector u toward the enemy and its perpendicular p, unit count n, ring spin.
(defrecord Geo [^double cx ^double cz ^double ex ^double ez ^double ux ^double uz ^double px ^double pz
                ^long n ^double spin])

(defn- geometry ^Geo [^Field field ^Field$Band b]
  (let [e (.enemy field)
        cx (.x b), cz (.z b), ex (.x e), ez (.z e)
        d (Math/max 1.0E-9 (Math/hypot (- ex cx) (- ez cz)))
        ux (/ (- ex cx) d)
        uz (/ (- ez cz) d)]
    (Geo. cx cz ex ez ux uz (- uz) ux (.size (.units b)) (* (double (.id b)) 0.7))))

(defn- xz ^doubles [^double x ^double z]
  (let [a (double-array 2)] (aset a 0 x) (aset a 1 z) a))

(defn- point-fn
  "Compiles a point spec (see the table above leader-preamble) into (fn [geo i] -> double[2])."
  [[kind a b]]
  (case kind
    :retreat    (let [k (double a)]
                  (fn [^Geo g ^long _i] (xz (- (.-cx g) (* k (.-ux g))) (- (.-cz g) (* k (.-uz g))))))
    :toward-foe (let [k (double a)]
                  (fn [^Geo g ^long _i] (xz (+ (.-cx g) (* k (.-ux g))) (+ (.-cz g) (* k (.-uz g))))))
    :ring       (let [r (double a)]
                  (fn [^Geo g ^long i]
                    (let [ang (+ (/ (* 2.0 Math/PI i) (.-n g)) (.-spin g))]
                      (xz (+ (.-ex g) (* r (Math/cos ang))) (+ (.-ez g) (* r (Math/sin ang)))))))
    :side       (let [s (double a), r (double b)]
                  (fn [^Geo g ^long i]
                    (let [side (if (even? i) 1.0 -1.0)]
                      (xz (+ (- (.-ex g) (* r (.-ux g))) (* side s (.-px g)))
                          (+ (- (.-ez g) (* r (.-uz g))) (* side s (.-pz g)))))))
    :grid       (fn [^Geo g ^long i]
                  (xz (+ (.-cx g) (double (- (* 2 (rem i 5)) 4)))
                      (+ (.-cz g) (double (- (rem (* 2 (quot i 5)) 10) 4)))))))

;; ---- the compiled doctrine ---------------------------------------------------------------------------------------

(defn- compile-general-rule [r]
  (assoc r :plan (Field$Plan/valueOf (name (:then r)))))

(defn- compile-leader-rule [{:keys [then] :as r}]
  (assoc r :act (Field$Act/valueOf (name (:act then))) :point (point-fn (:to then))))

(def ^:private general-table (mapv compile-general-rule general-rules))

(def ^:private leader-tables
  "Per plan (by ordinal): the preamble rules that apply to it, then the plan's own rules, compiled."
  (mapv (fn [^Field$Plan p]
          (let [k (keyword (.name p))
                rules (concat (remove #(contains? (:except %) k) leader-preamble) (get leader-rules k))]
            (when (empty? (get leader-rules k)) (throw (IllegalStateException. (str "no leader rules for " k))))
            (mapv compile-leader-rule rules)))
        (Field$Plan/values)))

;; ---- the general and the leader ----------------------------------------------------------------------------------

(defn general
  "One BandPlan per band, in band order."
  [^Field field]
  (let [world (world-facts field)]
    (into []
          (map (fn [^Field$Band b]
                 (let [rule (fire general-table (band-facts world b))
                       ^Field$Plan plan (:plan rule)
                       ^String why (:name rule)]
                   (Field$BandPlan. (.id b) plan why))))
          (.bands field))))

(defn- band-of ^Field$Band [^Field field ^long id]
  (or (reduce (fn [_ ^Field$Band b] (when (== id (.id b)) (reduced b))) nil (.bands field))
      (throw (IllegalArgumentException. (str "no band " id " in the field")))))

(defn leader
  "One Order per unit of the band `bp` names, in unit order."
  [^Field field ^Field$BandPlan bp ^long seed]
  (let [^Field$Band b (band-of field (.band bp))
        g (geometry field b)
        rules (nth leader-tables (.ordinal (.plan bp)))]
    (into []
          (map-indexed
            (fn [i ^Field$Unit u]
              (let [i (long i)
                    rule (or (fire rules (->UnitFacts (role-kw (.role u)) i (.health u)))
                             (throw (IllegalStateException. (str "no rule for unit " (.id u) " under " (.plan bp)))))
                    ^doubles pt ((:point rule) g i)
                    rng (Random. (bit-xor seed (unchecked-multiply (long (.id u)) golden)))
                    x (+ (aget pt 0) (- (* (.nextDouble rng) 2.0) 1.0))
                    z (+ (aget pt 1) (- (* (.nextDouble rng) 2.0) 1.0))
                    ^Field$Act act (:act rule)
                    ^String why (:name rule)]
                (Field$Order. (.id u) act x z why))))
          (.units b))))

(defn commander
  "The symbolic Commander."
  []
  (reify Commander
    (plan [_ field _seed] (general field))
    (lead [_ field bp seed] (leader field bp seed))))
