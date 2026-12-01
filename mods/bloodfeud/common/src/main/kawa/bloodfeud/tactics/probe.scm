;; Feasibility test C0.1 (DECISIONS.md D-35): proves the Kawa runtime and a class compiled ahead of time from Scheme
;; load inside the mod, on both loaders. Called by /bloodfeud bridge lisp through LispProbe.
(module-name bloodfeud.tactics.probe)

(define-simple-class KawaProbe (java.util.function.Supplier)
  ((get) ::java.lang.Object
   (let* ((rules (list (list "outmatched" (lambda (f) (< (car f) (* 0.6 (cadr f)))) 'retreat)
                       (list "press" (lambda (f) #t) 'assault)))
          (facts (list 3.0 10.0))
          (fired (let loop ((rs rules))
                   (if ((cadr (car rs)) facts) (car rs) (loop (cdr rs))))))
     ((string-append "kawa=" (kawa.Version:getVersion)
                     " rule=" (car fired) " -> " (symbol->string (caddr fired))):toString))))
