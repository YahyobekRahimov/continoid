// SwiftPM compiles every C file in the CBlake3 target for the active architecture.
// Upstream blake3_neon.c unconditionally includes <arm_neon.h>, which does not compile
// for x86_64 builds (including CodeQL's x86_64-traced build on Apple silicon).
#if defined(__aarch64__) && defined(__ARM_NEON) && !defined(__ARM_BIG_ENDIAN)
#include "blake3_neon.c"
#else
typedef int blake3_neon_not_available_on_this_architecture;
#endif
