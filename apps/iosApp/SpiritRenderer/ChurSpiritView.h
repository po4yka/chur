#import <UIKit/UIKit.h>
NS_ASSUME_NONNULL_BEGIN
@interface ChurSpiritView : UIView
- (instancetype)initWithModelURL:(NSURL *)url fallbackImage:(nullable UIImage *)image;
- (void)updateClip:(NSString *)clip serial:(int32_t)serial motionSerial:(int32_t)motionSerial
     reducedMotion:(BOOL)reducedMotion
            dragX:(float)dragX dragY:(float)dragY lookX:(float)lookX lookY:(float)lookY;
- (void)dispose;
@end
NS_ASSUME_NONNULL_END
