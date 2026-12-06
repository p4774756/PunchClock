#include <jni.h>
#include <stdlib.h>
#import <Cocoa/Cocoa.h>
#import <objc/runtime.h>

/*
 * 這個 JDK 的 AWTWindow 沒有覆寫 constrainFrameRect:toScreen:。
 * AppKit 因此不允許視窗上緣進入選單列：頭（留白）一貼到螢幕頂，整扇視窗就上不去。
 * 只放行標題以顯示名稱（由 Java 傳入 AppBranding.DISPLAY_NAME，例如 SysHelper）開頭的
 * 無邊框主視窗，其餘對話框仍用系統原本的限制。
 */

static NSRect (*ns_constrain)(id, SEL, NSRect, NSScreen *);
static int installed;
static NSString *displayName;

static NSString *punchclock_display_name(void) {
    return displayName != nil ? displayName : @"SysHelper";
}

static void punchclock_set_display_name(NSString *name) {
    if (name == nil || [name length] == 0) {
        name = @"SysHelper";
    }
    displayName = [name copy];
}

static NSRect punchclock_constrain(id self, SEL cmd, NSRect rect, NSScreen *screen) {
    NSWindow *window = (NSWindow *)self;
    NSString *title = [window title];
    BOOL main = (title != nil) && [title hasPrefix:punchclock_display_name()];
    BOOL borderless = ([window styleMask] & NSWindowStyleMaskTitled) == 0;
    if (main && borderless) {
        return rect;
    }
    if (ns_constrain != NULL) {
        return ns_constrain(self, cmd, rect, screen);
    }
    return rect;
}

static void punchclock_apply_display_name(void) {
    NSString *name = punchclock_display_name();
    [[NSProcessInfo processInfo] setProcessName:name];
    if (NSApp == nil) {
        return;
    }
    NSMenu *bar = [NSApp mainMenu];
    if (bar == nil || [bar numberOfItems] == 0) {
        return;
    }
    NSMenuItem *appItem = [bar itemAtIndex:0];
    [appItem setTitle:name];
    NSMenu *appMenu = [appItem submenu];
    if (appMenu != nil) {
        [appMenu setTitle:name];
    }
}

static void punchclock_install_class(Class cls, SEL sel, const char *types) {
    if (cls == Nil) {
        return;
    }
    if (class_addMethod(cls, sel, (IMP)punchclock_constrain, types)) {
        return;
    }
    unsigned int count = 0;
    Method *list = class_copyMethodList(cls, &count);
    for (unsigned int i = 0; i < count; i++) {
        if (method_getName(list[i]) == sel) {
            method_setImplementation(list[i], (IMP)punchclock_constrain);
        }
    }
    free(list);
}

JNIEXPORT void JNICALL Java_com_example_ui_MacFrames_allowOverflow(JNIEnv *env, jclass clazz, jstring jname) {
    (void)clazz;
    if (jname != NULL) {
        const jchar *chars = (*env)->GetStringChars(env, jname, NULL);
        if (chars != NULL) {
            jsize len = (*env)->GetStringLength(env, jname);
            punchclock_set_display_name([NSString stringWithCharacters:chars length:(NSUInteger)len]);
            (*env)->ReleaseStringChars(env, jname, chars);
        }
    }
    if (installed) {
        punchclock_apply_display_name();
        return;
    }
    installed = 1;
    punchclock_apply_display_name();
    SEL sel = @selector(constrainFrameRect:toScreen:);
    Method base = class_getInstanceMethod([NSWindow class], sel);
    if (base == NULL) {
        return;
    }
    ns_constrain = (NSRect (*)(id, SEL, NSRect, NSScreen *))method_getImplementation(base);
    const char *types = method_getTypeEncoding(base);
    punchclock_install_class(objc_getClass("AWTWindow_Normal"), sel, types);
    punchclock_install_class(objc_getClass("AWTWindow_Panel"), sel, types);
}
