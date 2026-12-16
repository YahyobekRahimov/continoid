#ifndef CONTINOID_CALL_TAP_H
#define CONTINOID_CALL_TAP_H
#include <CoreAudio/AudioHardware.h>
#include <CoreFoundation/CoreFoundation.h>
#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif
typedef struct ContinoidCallTap ContinoidCallTap;
// After a tap is allocated, even partial preparation returns an owned handle. Start reports
// preparation failures; release must succeed before the caller discards that handle.
ContinoidCallTap *_Nullable ContinoidCallTapPrepare(AudioObjectID process, CFStringRef _Nonnull uuid, OSStatus *_Nonnull status);
AudioObjectID ContinoidCallTapObject(const ContinoidCallTap *_Nonnull tap);
AudioObjectID ContinoidCallTapAggregate(const ContinoidCallTap *_Nonnull tap);
OSStatus ContinoidCallTapStart(ContinoidCallTap *_Nonnull tap);
OSStatus ContinoidCallTapArm(ContinoidCallTap *_Nonnull tap);
OSStatus ContinoidCallTapStop(ContinoidCallTap *_Nonnull tap);
bool ContinoidCallTapIsReading(const ContinoidCallTap *_Nonnull tap);
bool ContinoidCallTapIsClosing(const ContinoidCallTap *_Nonnull tap);
const char *_Nonnull ContinoidCallTapLastOperation(const ContinoidCallTap *_Nonnull tap);
// Success consumes the handle. Failure keeps it valid for a later cleanup retry.
OSStatus ContinoidCallTapRelease(ContinoidCallTap *_Nonnull tap);
#ifdef __cplusplus
}
#endif
#endif
