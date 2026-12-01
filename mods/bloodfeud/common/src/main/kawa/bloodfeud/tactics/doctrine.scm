;;; The war room of feasibility test C0, written as a symbolic system (DECISIONS.md D-35).
;;;
;;; The doctrine of mods/bloodfeud/TACTICS.md is data: the general's rules and the band leaders' rules below are
;;; quoted lists, with their conditions written in a small fact language over named facts.  At class load the
;;; doctrine is compiled into rule tables (a condition becomes a closure over a fact frame, a point spec becomes a
;;; placer); then, for every band or unit, the facts are observed into a frame and the first rule whose condition
;;; holds fires.  Its name is the plan's or the order's `why`.
;;;
;;; The Java reference is DoctrineCommander; CommanderEquivalenceTest holds the two to the same plans and orders,
;;; bit for bit.  So every number in the fact language is a double, and every floating-point formula is computed in
;;; the order TACTICS.md writes it (and the Java reference does).
;;;
;;; Everything shared is built once, when the class is initialised, and never changed; a frame or a scratch array
;;; belongs to one call, and every random draw comes from a java.util.Random made per unit.  So the commander is
;;; deterministic and thread-safe: the leaders of all bands can run at once on other threads.
;;;
;;; Compiled ahead of time to the class bloodfeud.tactics.KawaDoctrine, which SymbolicCommander loads by name.

(module-name bloodfeud.tactics.doctrine)
;; Run the module body (the doctrine tables) when the class is initialised, so a KawaDoctrine made from Java by
;; reflection finds them built.
(module-static 'init-run)

(define-alias Commander io.github.pirut.bloodfeud.feud.tactics.Commander)
(define-alias Field io.github.pirut.bloodfeud.feud.tactics.Field)
(define-alias Enemy io.github.pirut.bloodfeud.feud.tactics.Field$Enemy)
(define-alias Band io.github.pirut.bloodfeud.feud.tactics.Field$Band)
(define-alias Unit io.github.pirut.bloodfeud.feud.tactics.Field$Unit)
(define-alias BandPlan io.github.pirut.bloodfeud.feud.tactics.Field$BandPlan)
(define-alias Order io.github.pirut.bloodfeud.feud.tactics.Field$Order)
(define-alias Role io.github.pirut.bloodfeud.feud.tactics.Field$Role)
(define-alias Weapon io.github.pirut.bloodfeud.feud.tactics.Field$Weapon)
(define-alias Plan io.github.pirut.bloodfeud.feud.tactics.Field$Plan)
(define-alias Act io.github.pirut.bloodfeud.feud.tactics.Field$Act)
(define-alias JList java.util.List)
(define-alias ArrayList java.util.ArrayList)
(define-alias Random java.util.Random)
(define-alias Number java.lang.Number)
(define-alias JString java.lang.String)
(define-alias Math java.lang.Math)

;;; ================================================================================================================
;;; The doctrine, as data (TACTICS.md)

;; "Strength": the numbers.
(define weapon-factors '((MELEE 1.0) (BOW 1.2) (FIRE 1.4)))
(define role-weights '((SHIELD 1.2) (MELEE 1.0) (ARCHER 0.9) (SCOUT 0.5)))

;; "The general": one plan per band.  (name condition => plan)
;; The conditions speak of the facts of general-facts (below).
(define general-doctrine
  '((broken        (< morale 0.25)                                    => RETREAT)
    (outmatched    (< total-strength (* 0.6 threat))                  => RETREAT)
    (sheltered-foe (and foe-sheltered (>= archers 2))                 => SIEGE)
    (night-ambush  (and night (> dist 48.0) (eq? foe-weapon BOW))     => AMBUSH)
    (far-harass    (and (> dist 64.0) (>= archer-share 0.3))          => HARASS)
    (press         else                                               => ASSAULT)))

;; "A leader": one order per unit.  (name condition => act point)
;; The conditions speak of the facts of leader-facts (below).  A name with <role> in it stands for one rule per role
;; listed in its (role-in ...) condition.  Points:
;;   (retreat d)     band centre - d u            (u: unit vector from the band centre to the enemy)
;;   (toward-foe d)  band centre + d u
;;   (ring r)        enemy + r (cos a, sin a), a = 2 pi i / n + band.id x 0.7
;;   (side s r)      enemy - r u + side s p, side +1 for even i and -1 for odd i, p = (-u.z, u.x)
;;   (grid)          band centre + (2 (i mod 5) - 4, (2 floor(i/5)) mod 10 - 4)
(define leader-doctrine
  '((every-plan-but (AMBUSH)
      (wounded        (< health 0.25)                => FALL_BACK   (retreat 24)))
    (RETREAT
      (retreat        else                           => FALL_BACK   (retreat 24)))
    (SIEGE
      (siege-shield   (eq? role SHIELD)              => SHIELD_WALL (ring 12))
      (siege-archer   (eq? role ARCHER)              => FIRE        (ring 20))
      (siege-melee    (eq? role MELEE)               => HOLD        (ring 16))
      (siege-scout    (eq? role SCOUT)               => SCOUT       (ring 32)))
    (AMBUSH
      (ambush-scout   (eq? role SCOUT)               => SCOUT       (toward-foe 16))
      (ambush-<role>  (role-in SHIELD MELEE ARCHER)  => HOLD        (grid)))
    (HARASS
      (harass-archer  (eq? role ARCHER)              => FIRE        (ring 24))
      (harass-<role>  (role-in SHIELD MELEE SCOUT)   => HOLD        (ring 30)))
    (ASSAULT
      (assault-shield (eq? role SHIELD)              => ADVANCE     (ring 3))
      (assault-melee  (and (eq? role MELEE) (odd? i)) => FLANK      (side 8 4))
      (assault-melee  (eq? role MELEE)               => ADVANCE     (ring 3))
      (assault-archer (eq? role ARCHER)              => FIRE        (ring 16))
      (assault-scout  (eq? role SCOUT)               => FLANK       (side 16 4)))))

;; The jitter's per-unit seed mixer, 0x9E3779B97F4A7C15 as a signed long (TACTICS.md, "Jitter").
(define-constant golden ::long -7046029254386353131)

;;; ================================================================================================================
;;; Small helpers

(define (real x) ::double (exact->inexact x))
(define (num (x ::object)) ::double ((as Number x):doubleValue))
(define (name-of (s ::symbol)) ::JString (symbol->string s))

(define (fail-state (message ::JString)) (primitive-throw (java.lang.IllegalStateException message)))

;; The Java enums seen as symbols, so the rules can speak in plain names.
(define (enum-symbols (constants ::java.lang.Enum[])) ::object[]
  (let* ((n ::int constants:length) (out (object[] length: n)))
    (do ((k ::int 0 (+ k 1))) ((= k n) out)
      (set! (out k) (string->symbol ((constants k):name))))))

(define role-symbols ::object[] (enum-symbols (Role:values)))
(define weapon-symbols ::object[] (enum-symbols (Weapon:values)))
(define (role-symbol (r ::Role)) (role-symbols (r:ordinal)))
(define (weapon-symbol (w ::Weapon)) (weapon-symbols (w:ordinal)))

;; A table of numbers by symbol, as a double[] by enum ordinal; every constant must have its number.
(define (by-ordinal table (symbols ::object[])) ::double[]
  (let* ((n ::int symbols:length) (out (double[] length: n)))
    (do ((k ::int 0 (+ k 1))) ((= k n) out)
      (let ((entry (assq (symbols k) table)))
        (if (not entry) (fail-state (string-append "no number for " (symbol->string (symbols k)))))
        (set! (out k) (real (cadr entry)))))))

(define weapon-factor ::double[] (by-ordinal weapon-factors weapon-symbols))
(define role-weight ::double[] (by-ordinal role-weights role-symbols))

;;; ================================================================================================================
;;; Strength (TACTICS.md, "Strength")

;; 10 x health x weaponFactor x (sheltered ? 1.5 : 1) x (elevated ? 1.3 : 1), left to right.
(define (threat (e ::Enemy)) ::double
  (* (* (* (* 10.0 (e:health)) (weapon-factor ((e:weapon):ordinal)))
        (if (e:sheltered) 1.5 1.0))
     (if (e:elevated) 1.3 1.0)))

;; morale x sum of unit.health x roleWeight, summed in unit order.
(define (band-strength (b ::Band)) ::double
  (let* ((units ::JList (b:units)) (n ::int (units:size)))
    (let loop ((k ::int 0) (sum ::double 0.0))
      (if (< k n)
          (let ((u ::Unit (units:get k)))
            (loop (+ k 1) (+ sum (* (u:health) (role-weight ((u:role):ordinal))))))
          (* (b:morale) sum)))))

;; The sum over every band of the field, in band order.
(define (total-strength (f ::Field)) ::double
  (let* ((bands ::JList (f:bands)) (n ::int (bands:size)))
    (let loop ((k ::int 0) (total ::double 0.0))
      (if (< k n) (loop (+ k 1) (+ total (band-strength (bands:get k)))) total))))

(define (count-role (b ::Band) (role ::Role)) ::int
  (let* ((units ::JList (b:units)) (n ::int (units:size)))
    (let loop ((k ::int 0) (c ::int 0))
      (if (< k n)
          (loop (+ k 1) (if (eq? role ((as Unit (units:get k)):role)) (+ c 1) c))
          c))))

;;; ================================================================================================================
;;; The fact engine
;;;
;;; A fact sheet names the facts a decision is made on and says how each is found: observed from the field
;;; (`field`), from the band and the field (`band`), from the unit and its index (`unit`), or derived from the facts
;;; before it by a term of the fact language (`derived`).  The facts of one decision live in a frame, an object[] in
;;; sheet order; the conditions are compiled against the sheet, so a fact name becomes a slot.

(define general-facts
  `((night          field ,(lambda ((f ::Field)) (f:night)))
    (foe-sheltered  field ,(lambda ((f ::Field)) (let ((e ::Enemy (f:enemy))) (e:sheltered))))
    (foe-weapon     field ,(lambda ((f ::Field)) (let ((e ::Enemy (f:enemy))) (weapon-symbol (e:weapon)))))
    (threat         field ,(lambda ((f ::Field)) (threat (f:enemy))))
    (total-strength field ,total-strength)
    (morale         band  ,(lambda ((b ::Band) (f ::Field)) (b:morale)))
    (units          band  ,(lambda ((b ::Band) (f ::Field)) (let ((us ::JList (b:units))) (us:size))))
    (archers        band  ,(lambda ((b ::Band) (f ::Field)) (count-role b Role:ARCHER)))
    (dist           band  ,(lambda ((b ::Band) (f ::Field))
                             (let ((e ::Enemy (f:enemy))) (Math:hypot (- (b:x) (e:x)) (- (b:z) (e:z))))))
    (archer-share   derived (if (= units 0) 0.0 (/ archers units)))))

(define leader-facts
  `((role   unit ,(lambda ((u ::Unit) (i ::int)) (role-symbol (u:role))))
    (i      unit ,(lambda ((u ::Unit) (i ::int)) i))
    (health unit ,(lambda ((u ::Unit) (i ::int)) (u:health)))))

(define (fact-slot name sheet) ;; -> the slot of the fact `name`, or #f
  (let loop ((s sheet) (k 0))
    (cond ((null? s) #f)
          ((eq? name (caar s)) k)
          (else (loop (cdr s) (+ k 1))))))

;; ---- the fact language -----------------------------------------------------------------------------------------
;;
;; term: a number (a double), a fact name, any other symbol (itself: a role, a weapon), or
;;       (if test term term), (+ term term ...), (- ...), (* ...), (/ ...) in doubles, folded left to right.
;; test: else, a fact name (a truth), (and test ...), (or test ...), (not test), (< term term) and <= > >= =
;;       (as doubles), (eq? term term), (odd? term), (role-in symbol ...).
;; Each compiles to a procedure of the frame.

(define (compile-term term sheet) ::procedure
  (cond ((number? term)
         (let ((v ::double (real term))) (lambda (fr) v)))
        ((symbol? term)
         (let ((slot (fact-slot term sheet)))
           (if slot
               (let ((k ::int slot)) (lambda ((fr ::object[])) (fr k)))
               (lambda (fr) term))))
        ((and (pair? term) (eq? (car term) 'if))
         (let ((t (compile-test (cadr term) sheet))
               (a (compile-term (caddr term) sheet))
               (b (compile-term (cadddr term) sheet)))
           (lambda (fr) (if (t fr) (a fr) (b fr)))))
        ((and (pair? term) (memq (car term) '(+ - * /)))
         (let loop ((acc (compile-term (cadr term) sheet)) (rest (cddr term)))
           (if (null? rest)
               acc
               (loop (arithmetic (car term) acc (compile-term (car rest) sheet)) (cdr rest)))))
        (else (error "not a term of the doctrine:" term))))

(define (arithmetic op (a ::procedure) (b ::procedure)) ::procedure
  (case op
    ((+) (lambda (fr) (+ (num (a fr)) (num (b fr)))))
    ((-) (lambda (fr) (- (num (a fr)) (num (b fr)))))
    ((*) (lambda (fr) (* (num (a fr)) (num (b fr)))))
    ((/) (lambda (fr) (/ (num (a fr)) (num (b fr)))))))

(define (compile-test test sheet) ::procedure
  (cond ((eq? test 'else) (lambda (fr) #t))
        ((symbol? test) (compile-term test sheet))
        ((not (pair? test)) (error "not a test of the doctrine:" test))
        (else
         (let ((op (car test)) (args (cdr test)))
           (case op
             ((and) (if (null? args)
                        (lambda (fr) #t)
                        (let ((t (compile-test (car args) sheet)) (rest (compile-test (cons 'and (cdr args)) sheet)))
                          (if (null? (cdr args)) t (lambda (fr) (if (t fr) (rest fr) #f))))))
             ((or) (if (null? args)
                       (lambda (fr) #f)
                       (let ((t (compile-test (car args) sheet)) (rest (compile-test (cons 'or (cdr args)) sheet)))
                         (if (null? (cdr args)) t (lambda (fr) (if (t fr) #t (rest fr)))))))
             ((not) (let ((t (compile-test (car args) sheet))) (lambda (fr) (not (t fr)))))
             ((< <= > >= =) (comparison op (compile-term (car args) sheet) (compile-term (cadr args) sheet)))
             ((eq?) (let ((a (compile-term (car args) sheet)) (b (compile-term (cadr args) sheet)))
                      (lambda (fr) (eq? (a fr) (b fr)))))
             ((odd?) (let ((a (compile-term (car args) sheet)))
                       (lambda (fr) (not (= 0 (bitwise-and ((as Number (a fr)):longValue) 1))))))
             ((role-in) (compile-test (cons 'or (map (lambda (r) (list 'eq? 'role r)) args)) sheet))
             (else (error "not a test of the doctrine:" test)))))))

(define (comparison op (a ::procedure) (b ::procedure)) ::procedure
  (case op
    ((<)  (lambda (fr) (<  (num (a fr)) (num (b fr)))))
    ((<=) (lambda (fr) (<= (num (a fr)) (num (b fr)))))
    ((>)  (lambda (fr) (>  (num (a fr)) (num (b fr)))))
    ((>=) (lambda (fr) (>= (num (a fr)) (num (b fr)))))
    ((=)  (lambda (fr) (=  (num (a fr)) (num (b fr)))))))

;; ---- observing facts into a frame --------------------------------------------------------------------------------

;; A compiled fact sheet: per slot, the kind of the fact and the procedure that finds it.
(define-simple-class Facts ()
  (size ::int)
  (kinds ::object[])
  (finders ::procedure[]))

(define (compile-facts sheet) ::Facts
  (let* ((n ::int (length sheet))
         (facts (Facts size: n kinds: (object[] length: n) finders: (procedure[] length: n))))
    (let loop ((s sheet) (k ::int 0))
      (if (pair? s)
          (let ((kind (cadar s)) (how (caddar s)))
            (set! (facts:kinds k) kind)
            (set! (facts:finders k) (if (eq? kind 'derived) (compile-term how sheet) how))
            (loop (cdr s) (+ k 1)))
          facts))))

;; Fill the frame's facts of kind `kind`: (finder field) for a field fact, (finder band field) or (finder unit i) for
;; a band or unit fact, and (finder frame) for a derived one.
(define (observe! (facts ::Facts) (fr ::object[]) kind a b) ::void
  (let ((kinds facts:kinds) (finders facts:finders) (n facts:size))
    (do ((k ::int 0 (+ k 1))) ((= k n))
      (if (eq? kind (kinds k))
          (let ((find ::procedure (finders k)))
            (set! (fr k) (cond ((eq? kind 'derived) (find fr))
                               ((eq? kind 'field) (find a))
                               (else (find a b)))))))))

;;; ================================================================================================================
;;; Rules: the doctrine compiled

;; A compiled rule: its name (the why), its condition over a frame, and what it decides (a Plan, or an act and a
;; placer for the order's point).
(define-simple-class Rule ()
  (why ::JString)
  (holds ::procedure)
  (plan ::Plan)
  (act ::Act)
  (place ::procedure))

;; The engine: the first rule of `rules` whose condition holds on the frame, or #f.
(define (fire rules fr) ::Rule
  (let loop ((rs rules))
    (cond ((null? rs) #!null)
          (((as Rule (car rs)):holds fr) (car rs))
          (else (loop (cdr rs))))))

;; ---- points ------------------------------------------------------------------------------------------------------

;; One band's bearings: its centre, the enemy, the unit vector u toward the enemy and its perpendicular p, the number
;; of its units and the spin of its rings.
(define-simple-class Bearings ()
  (cx ::double) (cz ::double) (ex ::double) (ez ::double)
  (ux ::double) (uz ::double) (px ::double) (pz ::double)
  (n ::int) (spin ::double))

(define (bearings (b ::Band) (e ::Enemy)) ::Bearings
  (let* ((cx (b:x)) (cz (b:z)) (ex (e:x)) (ez (e:z))
         (d ::double (Math:max 1e-9 (Math:hypot (- ex cx) (- ez cz))))
         (ux ::double (/ (- ex cx) d))
         (uz ::double (/ (- ez cz) d))
         (units ::JList (b:units)))
    (Bearings cx: cx cz: cz ex: ex ez: ez ux: ux uz: uz px: (- uz) pz: ux
              n: (units:size) spin: (* (b:id) 0.7))))

;; A point spec compiles to a placer: (placer bearings i xz) writes the point of unit i into xz.
(define (compile-point spec) ::procedure
  (let ((kind (car spec)) (args (cdr spec)))
    (case kind
      ((retreat)
       (let ((d ::double (real (car args))))
         (lambda ((g ::Bearings) (i ::int) (xz ::double[]))
           (set! (xz 0) (- g:cx (* d g:ux)))
           (set! (xz 1) (- g:cz (* d g:uz))))))
      ((toward-foe)
       (let ((d ::double (real (car args))))
         (lambda ((g ::Bearings) (i ::int) (xz ::double[]))
           (set! (xz 0) (+ g:cx (* d g:ux)))
           (set! (xz 1) (+ g:cz (* d g:uz))))))
      ((ring)
       (let ((r ::double (real (car args))))
         (lambda ((g ::Bearings) (i ::int) (xz ::double[]))
           (let ((a ::double (+ (/ (* (* 2.0 Math:PI) i) g:n) g:spin)))
             (set! (xz 0) (+ g:ex (* r (Math:cos a))))
             (set! (xz 1) (+ g:ez (* r (Math:sin a))))))))
      ((side)
       (let ((s ::double (real (car args))) (r ::double (real (cadr args))))
         (lambda ((g ::Bearings) (i ::int) (xz ::double[]))
           (let ((side ::double (if (= 0 (bitwise-and i 1)) 1.0 -1.0)))
             (set! (xz 0) (+ (- g:ex (* r g:ux)) (* (* side s) g:px)))
             (set! (xz 1) (+ (- g:ez (* r g:uz)) (* (* side s) g:pz)))))))
      ((grid)
       (lambda ((g ::Bearings) (i ::int) (xz ::double[]))
         (set! (xz 0) (+ g:cx (- (* 2 (remainder i 5)) 4)))
         (set! (xz 1) (+ g:cz (- (remainder (* 2 (quotient i 5)) 10) 4)))))
      (else (error "not a point of the doctrine:" spec)))))

;; ---- compiling the rule tables -----------------------------------------------------------------------------------

(define general-sheet ::Facts (compile-facts general-facts))
(define leader-sheet ::Facts (compile-facts leader-facts))

;; (name condition => plan)
(define (compile-general-rule rule) ::Rule
  (let ((name (car rule)) (condition (cadr rule)) (plan (cadddr rule)))
    (Rule why: (name-of name) holds: (compile-test condition general-facts)
          plan: (Plan:valueOf (name-of plan)))))

;; (name condition => act point), with a <role> name expanded to one rule per role of its (role-in ...) condition.
(define (compile-leader-rules rule) ;; -> list of Rule
  (let* ((name ::JString (name-of (car rule))) (condition (cadr rule))
         (act ::Act (Act:valueOf (name-of (cadddr rule))))
         (place (compile-point (car (cddddr rule)))))
    (define (make why condition)
      (Rule why: why holds: (compile-test condition leader-facts) act: act place: place))
    (if (name:contains "<role>")
        (map (lambda (role)
               (make (name:replace "<role>" ((name-of role):toLowerCase java.util.Locale:ROOT))
                     (list 'eq? 'role role)))
             (cdr condition))
        (list (make name condition)))))

(define general-rules (map compile-general-rule general-doctrine))

;; Per plan, by ordinal: the every-plan-but rules that apply to it, then the plan's own rules.
(define leader-rules ::object[]
  (let* ((plans (Plan:values)) (n ::int plans:length) (out (object[] length: n)))
    (do ((k ::int 0 (+ k 1))) ((= k n) out)
      (let* ((plan (string->symbol ((plans k):name)))
             (own (assq plan leader-doctrine))
             (before (apply append
                            (map (lambda (section)
                                   (if (and (eq? (car section) 'every-plan-but) (not (memq plan (cadr section))))
                                       (cddr section)
                                       '()))
                                 leader-doctrine))))
        (if (not own) (fail-state (string-append "no leader rules for " (symbol->string plan))))
        (set! (out k) (apply append (map compile-leader-rules (append before (cdr own)))))))))

;;; ================================================================================================================
;;; The general and the leader

;; One BandPlan per band, in band order.
(define (general (field ::Field)) ::JList
  (let* ((bands ::JList (field:bands))
         (n ::int (bands:size))
         (out (ArrayList n))
         (world (object[] length: general-sheet:size)))
    (observe! general-sheet world 'field field #!null)
    (do ((k ::int 0 (+ k 1))) ((= k n) out)
      (let ((b ::Band (bands:get k))
            (fr ::object[] (world:clone)))
        (observe! general-sheet fr 'band b field)
        (observe! general-sheet fr 'derived #!null #!null)
        (let ((rule (fire general-rules fr)))
          (out:add (BandPlan (b:id) rule:plan rule:why)))))))

(define (band-of (field ::Field) (id ::int)) ::Band
  (let* ((bands ::JList (field:bands)) (n ::int (bands:size)))
    (let loop ((k ::int 0))
      (if (= k n)
          (primitive-throw
           (java.lang.IllegalArgumentException (JString:format "no band %d in the field" id)))
          (let ((b ::Band (bands:get k)))
            (if (= id (b:id)) b (loop (+ k 1))))))))

;; One Order per unit of the band the plan names, in unit order.
(define (leader (field ::Field) (bp ::BandPlan) (seed ::long)) ::JList
  (let* ((b ::Band (band-of field (bp:band)))
         (g (bearings b (field:enemy)))
         (rules (leader-rules ((bp:plan):ordinal)))
         (units ::JList (b:units))
         (n ::int (units:size))
         (out (ArrayList n))
         (fr (object[] length: leader-sheet:size))
         (xz (double[] length: 2)))
    (do ((i ::int 0 (+ i 1))) ((= i n) out)
      (let ((u ::Unit (units:get i)))
        (observe! leader-sheet fr 'unit u i)
        (let ((rule (fire rules fr)))
          (if (eq? rule #!null)
              (fail-state (JString:format "no rule for unit %d under %s" (u:id) (bp:plan))))
          (rule:place g i xz)
          (let* ((rng (Random (bitwise-xor seed (* (as long (u:id)) golden))))
                 (x ::double (+ (xz 0) (- (* (rng:nextDouble) 2.0) 1.0)))
                 (z ::double (+ (xz 1) (- (* (rng:nextDouble) 2.0) 1.0))))
            (out:add (Order (u:id) rule:act x z rule:why))))))))

;;; ================================================================================================================
;;; The Commander

(define-simple-class KawaDoctrine (Commander)
  ((plan (field ::Field) (seed ::long)) ::JList
   (general field))
  ((lead (field ::Field) (bp ::BandPlan) (seed ::long)) ::JList
   (leader field bp seed)))
