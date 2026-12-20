#import "CMacVirtualDisplay.h"

// CoreGraphics implements these classes, but does not declare them in the public SDK.
// Resolve them at runtime so ordinary screen sharing still works if the API disappears.
@interface NSObject (ContinoidVirtualDisplayAPI)
- (void)setName:(NSString *)name;
- (void)setMaxPixelsWide:(unsigned int)width;
- (void)setMaxPixelsHigh:(unsigned int)height;
- (void)setSizeInMillimeters:(CGSize)size;
- (void)setVendorID:(unsigned int)vendor;
- (void)setProductID:(unsigned int)product;
- (void)setSerialNum:(unsigned int)serial;
- (void)setDispatchQueue:(dispatch_queue_t)queue;
- (instancetype)initWithDescriptor:(NSObject *)descriptor;
- (CGDirectDisplayID)displayID;
- (BOOL)applySettings:(NSObject *)settings;
- (void)setHiDPI:(unsigned int)hiDPI;
- (void)setModes:(NSArray *)modes;
- (instancetype)initWithWidth:(NSUInteger)width height:(NSUInteger)height refreshRate:(double)refreshRate;
@end

BOOL ContinoidVirtualDisplaySupported(void) {
    Class descriptor = NSClassFromString(@"CGVirtualDisplayDescriptor");
    Class display = NSClassFromString(@"CGVirtualDisplay");
    Class settings = NSClassFromString(@"CGVirtualDisplaySettings");
    Class mode = NSClassFromString(@"CGVirtualDisplayMode");
    return [descriptor instancesRespondToSelector:@selector(setDispatchQueue:)] &&
           [descriptor instancesRespondToSelector:@selector(setSerialNum:)] &&
           [display instancesRespondToSelector:@selector(initWithDescriptor:)] &&
           [display instancesRespondToSelector:@selector(applySettings:)] &&
           [display instancesRespondToSelector:@selector(displayID)] &&
           [settings instancesRespondToSelector:@selector(setModes:)] &&
           [mode instancesRespondToSelector:@selector(initWithWidth:height:refreshRate:)];
}

NSObject *ContinoidCreateVirtualDisplay(NSString *name, uint32_t width, uint32_t height,
                                      uint32_t serial, CGDirectDisplayID *displayID) {
    *displayID = kCGNullDirectDisplay;
    if (!ContinoidVirtualDisplaySupported() || !width || !height || !serial) return nil;
    @try {
        NSObject *descriptor = [NSClassFromString(@"CGVirtualDisplayDescriptor") new];
        [descriptor setName:name];
        [descriptor setMaxPixelsWide:width];
        [descriptor setMaxPixelsHigh:height];
        double scale = 260.0 / MAX(width, height);
        [descriptor setSizeInMillimeters:CGSizeMake(width * scale, height * scale)];
        [descriptor setVendorID:0x434E];
        [descriptor setProductID:1];
        [descriptor setSerialNum:serial];
        [descriptor setDispatchQueue:dispatch_get_main_queue()];
        NSObject *display = [[NSClassFromString(@"CGVirtualDisplay") alloc] initWithDescriptor:descriptor];
        if (!display) { NSLog(@"Continoid could not initialize virtual display"); return nil; }
        NSObject *mode = [[NSClassFromString(@"CGVirtualDisplayMode") alloc] initWithWidth:width height:height refreshRate:60.0];
        if (!mode) { NSLog(@"Continoid could not initialize virtual display mode"); return nil; }
        NSObject *settings = [NSClassFromString(@"CGVirtualDisplaySettings") new];
        [settings setHiDPI:0];
        [settings setModes:@[mode]];
        if (![display applySettings:settings]) { NSLog(@"Continoid could not configure virtual display"); return nil; }
        *displayID = [display displayID];
        return *displayID == kCGNullDirectDisplay ? nil : display;
    } @catch (NSException *exception) {
        NSLog(@"Continoid virtual display could not be created: %@", exception.name);
        return nil;
    }
}
