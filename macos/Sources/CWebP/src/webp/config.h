// Generated configuration for the vendored libwebp sources compiled by SwiftPM.
// The source subset omits the x86 SIMD implementations, so only enable NEON on arm64.
#ifndef CONTINOID_WEBP_CONFIG_H_
#define CONTINOID_WEBP_CONFIG_H_

#if defined(__aarch64__) || defined(__ARM_NEON__)
#define WEBP_HAVE_NEON 1
#endif

#if defined(__clang__)
#if __has_builtin(__builtin_bswap16)
#define HAVE_BUILTIN_BSWAP16 1
#endif
#if __has_builtin(__builtin_bswap32)
#define HAVE_BUILTIN_BSWAP32 1
#endif
#if __has_builtin(__builtin_bswap64)
#define HAVE_BUILTIN_BSWAP64 1
#endif
#endif

#endif  // CONTINOID_WEBP_CONFIG_H_
