#import <Foundation/Foundation.h>
#import <CoreGraphics/CoreGraphics.h>

NS_ASSUME_NONNULL_BEGIN
BOOL ContinoidVirtualDisplaySupported(void);
NSObject * _Nullable ContinoidCreateVirtualDisplay(NSString *name, uint32_t width, uint32_t height,
                                                  uint32_t serial, CGDirectDisplayID *displayID);
NS_ASSUME_NONNULL_END
