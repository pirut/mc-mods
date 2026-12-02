;; Tools for the Blood Feud test bridge: `guix shell -m tools/bridge/manifest.scm`.
;; Gradle itself comes from ./gradlew (it downloads the Gradle it pins); it only needs a JDK 21.
(specifications->manifest
 '("openjdk@21:jdk"
   "python"
   "coreutils"
   "bash"
   "git"
   "nss-certs"
   "node"))
