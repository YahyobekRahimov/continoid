#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/// Registry IDs of Android USB devices in ordinary mode and accessory-mode data interfaces.
NSArray<NSNumber *> *CTAOADeviceIDs(void);
NSArray<NSNumber *> *CTAOAInterfaceIDs(void);
BOOL CTAOAStart(uint64_t registryID);

@interface CTAOAChannel : NSObject
- (nullable instancetype)initWithRegistryID:(uint64_t)registryID;
/// One USB transfer, at most 16 KiB. A failed transfer or detached accessory returns nil.
- (nullable NSData *)readPacket;
- (BOOL)writePacket:(NSData *)packet;
/// Cancels outstanding transfers, then releases the exclusive interface.
- (void)close;
@end

NS_ASSUME_NONNULL_END
