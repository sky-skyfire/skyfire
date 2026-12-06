#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <android/log.h>

#define LOG_TAG "skyfire-kbd"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

/* 旧版 uinput 建设备用的结构体；NDK 头文件里不一定还有 uinput_user_dev */
struct sky_user_dev {
    char name[80];
    struct input_id id;
    __u32 ff_effects_max;
    __s32 absmax[64];
    __s32 absmin[64];
    __s32 absfuzz[64];
    __s32 absflat[64];
};

static int g_fd = -1;

/* Java 的 deviceName 是可选的 UTF-8 字符串；空值/空串回退，避免 uinput/UHID 设备名为空 */
static void copy_device_name(JNIEnv *env, jstring src, char *dst, size_t size) {
    const char *fallback = "Skyfire Keyboard";
    const char *s = NULL;
    if (src != NULL) s = (*env)->GetStringUTFChars(env, src, NULL);
    if (s == NULL || s[0] == '\0') {
        strncpy(dst, fallback, size - 1);
    } else {
        strncpy(dst, s, size - 1);
    }
    dst[size - 1] = '\0';
    if (s != NULL) (*env)->ReleaseStringUTFChars(env, src, s);
}

JNIEXPORT jboolean JNICALL
Java_com_skyfire_piano_inject_NativeKeyboard_create0(JNIEnv *env, jobject thiz, jintArray codes,
                                                     jstring deviceName, jint vendorId,
                                                     jint productId, jint deviceVersion) {
    (void) thiz;
    if (g_fd >= 0) return JNI_TRUE;
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) {
        LOGE("open /dev/uinput failed: %d", errno);
        return JNI_FALSE;
    }
    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0) {
        LOGE("UI_SET_EVBIT failed: %d", errno);
        close(fd);
        return JNI_FALSE;
    }
    jsize n = (*env)->GetArrayLength(env, codes);
    jint *arr = (*env)->GetIntArrayElements(env, codes, NULL);
    if (arr == NULL) {
        close(fd);
        return JNI_FALSE;
    }
    for (jsize i = 0; i < n; i++) {
        if (ioctl(fd, UI_SET_KEYBIT, arr[i]) < 0) {
            LOGE("UI_SET_KEYBIT(%d) failed: %d", arr[i], errno);
            (*env)->ReleaseIntArrayElements(env, codes, arr, JNI_ABORT);
            close(fd);
            return JNI_FALSE;
        }
    }
    (*env)->ReleaseIntArrayElements(env, codes, arr, JNI_ABORT);

    struct sky_user_dev dev;
    memset(&dev, 0, sizeof(dev));
    copy_device_name(env, deviceName, dev.name, sizeof(dev.name));
    dev.id.bustype = BUS_USB;
    dev.id.vendor = (__u16) (vendorId & 0xFFFF);
    dev.id.product = (__u16) (productId & 0xFFFF);
    dev.id.version = (__u16) (deviceVersion & 0xFFFF);
    if (write(fd, &dev, sizeof(dev)) != (ssize_t) sizeof(dev)) {
        LOGE("write uinput_user_dev failed: %d", errno);
        close(fd);
        return JNI_FALSE;
    }
    if (ioctl(fd, UI_DEV_CREATE) < 0) {
        LOGE("UI_DEV_CREATE failed: %d", errno);
        close(fd);
        return JNI_FALSE;
    }
    g_fd = fd;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeKeyboard_send0(JNIEnv *env, jobject thiz, jint code, jboolean down) {
    (void) env;
    (void) thiz;
    if (g_fd < 0) return;
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = EV_KEY;
    ev.code = (unsigned short) code;
    ev.value = down ? 1 : 0;
    if (write(g_fd, &ev, sizeof(ev)) != (ssize_t) sizeof(ev)) return;
    memset(&ev, 0, sizeof(ev));
    ev.type = EV_SYN;
    ev.code = SYN_REPORT;
    ev.value = 0;
    write(g_fd, &ev, sizeof(ev));
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeKeyboard_destroy0(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (g_fd < 0) return;
    ioctl(g_fd, UI_DEV_DESTROY);
    close(g_fd);
    g_fd = -1;
}

/* ================= UHID：HID 设备后端 =================
 *
 * 和上面的 uinput 不同，这里在 /dev/uhid 上创建一个真正的 HID 设备：
 * 内核 HID 层解析 report descriptor，再把按键送进 input 子系统。
 * 设备描述符是 98 位 bitmap（usage 0x04..0x65）+ 1 字节修饰键，
 * 因此没有 boot keyboard 的 6KRO 限制，15 键和弦可以同时按。
 */
#include <poll.h>
#include <stdint.h>
#include <linux/uhid.h>

static int g_uhid_fd = -1;
static uint8_t g_uhid_bitmap[13];
static uint8_t g_uhid_usages[32];
static int g_uhid_count = 0;

static const unsigned char UHID_REPORT_DESC[] = {
    0x05, 0x01,       /* Usage Page (Generic Desktop) */
    0x09, 0x06,       /* Usage (Keyboard) */
    0xA1, 0x01,       /* Collection (Application) */

    /* 8 个修饰键位 */
    0x05, 0x07,       /* Usage Page (Keyboard/Keypad) */
    0x19, 0xE0,       /* Usage Minimum (0xE0) */
    0x29, 0xE7,       /* Usage Maximum (0xE7) */
    0x15, 0x00,       /* Logical Minimum (0) */
    0x25, 0x01,       /* Logical Maximum (1) */
    0x75, 0x01,       /* Report Size (1) */
    0x95, 0x08,       /* Report Count (8) */
    0x81, 0x02,       /* Input (Data,Var,Abs) */

    /* usage 0x04..0x65 的 98 位按键 bitmap */
    0x05, 0x07,
    0x19, 0x04,       /* Usage Minimum (0x04) */
    0x29, 0x65,       /* Usage Maximum (0x65) */
    0x15, 0x00,
    0x25, 0x01,
    0x75, 0x01,
    0x95, 0x62,       /* Report Count (98) */
    0x81, 0x02,

    0xC0,             /* End Collection */
};

JNIEXPORT jboolean JNICALL
Java_com_skyfire_piano_inject_NativeUhid_create0(JNIEnv *env, jobject thiz, jintArray usages,
                                                 jstring deviceName, jint vendorId,
                                                 jint productId, jint deviceVersion) {
    (void) thiz;
    if (g_uhid_fd >= 0) return JNI_TRUE;
    if (usages == NULL) return JNI_FALSE;
    jsize n = (*env)->GetArrayLength(env, usages);
    if (n <= 0 || n > 32) return JNI_FALSE;
    jint *arr = (*env)->GetIntArrayElements(env, usages, NULL);
    if (arr == NULL) return JNI_FALSE;
    for (jsize i = 0; i < n; i++) {
        int usage = (int) arr[i];
        if (usage < 0x04 || usage > 0x65) {
            (*env)->ReleaseIntArrayElements(env, usages, arr, JNI_ABORT);
            return JNI_FALSE;
        }
        g_uhid_usages[i] = (uint8_t) usage;
    }
    (*env)->ReleaseIntArrayElements(env, usages, arr, JNI_ABORT);

    int fd = open("/dev/uhid", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        LOGE("open /dev/uhid failed: %d", errno);
        return JNI_FALSE;
    }

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_CREATE2;
    copy_device_name(env, deviceName, (char *) ev.u.create2.name,
                     sizeof(ev.u.create2.name));
    strncpy((char *) ev.u.create2.phys, "uhid/skyfire",
            sizeof(ev.u.create2.phys) - 1);
    ev.u.create2.rd_size = (__u16) sizeof(UHID_REPORT_DESC);
    ev.u.create2.bus = BUS_USB;
    ev.u.create2.vendor = (__u16) (vendorId & 0xFFFF);
    ev.u.create2.product = (__u16) (productId & 0xFFFF);
    ev.u.create2.version = (__u16) (deviceVersion & 0xFFFF);
    memcpy(ev.u.create2.rd_data, UHID_REPORT_DESC, sizeof(UHID_REPORT_DESC));

    if (write(fd, &ev, sizeof(ev)) != (ssize_t) sizeof(ev)) {
        LOGE("UHID_CREATE2 failed: %d", errno);
        close(fd);
        return JNI_FALSE;
    }

    /* 等 UHID_START；等不到也继续，设备可能已经创建，只是事件还没读出来 */
    struct pollfd pfd;
    pfd.fd = fd;
    pfd.events = POLLIN;
    pfd.revents = 0;
    if (poll(&pfd, 1, 800) > 0) {
        struct uhid_event start_ev;
        ssize_t r = read(fd, &start_ev, sizeof(start_ev));
        if (r > 0) {
            LOGE("UHID event type=%u", start_ev.type);
        }
    }

    memset(g_uhid_bitmap, 0, sizeof(g_uhid_bitmap));
    g_uhid_count = (int) n;
    g_uhid_fd = fd;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeUhid_send0(JNIEnv *env, jobject thiz,
                                               jint index, jboolean down) {
    (void) env;
    (void) thiz;
    if (g_uhid_fd < 0 || index < 0 || index >= g_uhid_count) return;
    int bit = (int) g_uhid_usages[index] - 0x04;
    if (bit < 0 || bit >= 98) return;
    if (down) {
        g_uhid_bitmap[bit / 8] |= (uint8_t) (1u << (bit % 8));
    } else {
        g_uhid_bitmap[bit / 8] &= (uint8_t) ~(1u << (bit % 8));
    }

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_INPUT2;
    ev.u.input2.size = 1 + sizeof(g_uhid_bitmap);
    ev.u.input2.data[0] = 0; /* modifiers */
    memcpy(ev.u.input2.data + 1, g_uhid_bitmap, sizeof(g_uhid_bitmap));
    if (write(g_uhid_fd, &ev, sizeof(ev)) != (ssize_t) sizeof(ev)) {
        LOGE("UHID_INPUT2 failed: %d", errno);
    }
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeUhid_destroy0(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (g_uhid_fd < 0) return;
    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_DESTROY;
    (void) write(g_uhid_fd, &ev, sizeof(ev));
    close(g_uhid_fd);
    g_uhid_fd = -1;
    g_uhid_count = 0;
    memset(g_uhid_bitmap, 0, sizeof(g_uhid_bitmap));
}

/* ================= 虚拟手柄（UHID） =================
 *
 * Sky 只把「真正的 HID 手柄」当手柄；uinput 直接暴露 BTN_* 会被它当键盘。
 * 这里走 /dev/uhid，支持两套 HID 描述符：
 *   - generic：Generic Desktop / Game Pad，7 字节报告（Xbox 360 预设）
 *   - ds4：DualShock 4 v1 USB 的 515 字节描述符，64 字节报告（实验预设）
 *
 * 设备名/VID/PID/phys 由 Kotlin 传进来；默认 Xbox 360。
 */
#include <pthread.h>
#include "ds4_desc.h"

static int g_pad_fd = -1;
static int g_pad_ds4 = 0;
static uint8_t g_pad_report[64];
static int g_pad_hat_x = 0;
static int g_pad_hat_y = 0;
static pthread_t g_pad_thread;
static volatile int g_pad_thread_run = 0;
static pthread_mutex_t g_pad_lock = PTHREAD_MUTEX_INITIALIZER;

static const unsigned char UHID_PAD_REPORT_DESC[] = {
    0x05, 0x01,        /* Usage Page (Generic Desktop) */
    0x09, 0x05,        /* Usage (Game Pad) */
    0xA1, 0x01,        /* Collection (Application) */

    /* 4 个 8 位轴：X / Y / RX / RY */
    0x15, 0x00,        /* Logical Minimum (0) */
    0x25, 0xFF,        /* Logical Maximum (255) */
    0x75, 0x08,        /* Report Size (8) */
    0x95, 0x04,        /* Report Count (4) */
    0x09, 0x30,        /* Usage (X) */
    0x09, 0x31,        /* Usage (Y) */
    0x09, 0x33,        /* Usage (Rx) */
    0x09, 0x34,        /* Usage (Ry) */
    0x81, 0x02,        /* Input (Data,Var,Abs) */

    /* 十字键：4 位 Hat switch + 4 位填充 */
    0x09, 0x39,        /* Usage (Hat switch) */
    0x15, 0x00,        /* Logical Minimum (0) */
    0x25, 0x07,        /* Logical Maximum (7) */
    0x35, 0x00,        /* Physical Minimum (0) */
    0x46, 0x3B, 0x01,  /* Physical Maximum (315) */
    0x65, 0x14,        /* Unit (Eng Rot: Degree) */
    0x75, 0x04,        /* Report Size (4) */
    0x95, 0x01,        /* Report Count (1) */
    0x81, 0x42,        /* Input (Data,Var,Abs,Null State) */
    0x65, 0x00,        /* Unit (None) */
    0x75, 0x04,        /* Report Size (4) */
    0x95, 0x01,        /* Report Count (1) */
    0x81, 0x01,        /* Input (Const) */

    /* 15 个按键，最后 1 位填充 */
    0x05, 0x09,        /* Usage Page (Button) */
    0x19, 0x01,        /* Usage Minimum (1) */
    0x29, 0x0F,        /* Usage Maximum (15) */
    0x15, 0x00,        /* Logical Minimum (0) */
    0x25, 0x01,        /* Logical Maximum (1) */
    0x75, 0x01,        /* Report Size (1) */
    0x95, 0x0F,        /* Report Count (15) */
    0x81, 0x02,        /* Input (Data,Var,Abs) */
    0x75, 0x01,        /* Report Size (1) */
    0x95, 0x01,        /* Report Count (1) */
    0x81, 0x01,        /* Input (Const) */

    0xC0               /* End Collection */
};

static void pad_init_report(void) {
    memset(g_pad_report, 0, sizeof(g_pad_report));
    if (g_pad_ds4) {
        g_pad_report[0] = 0x01; /* report ID */
        g_pad_report[1] = 128;  /* LX */
        g_pad_report[2] = 128;  /* LY */
        g_pad_report[3] = 128;  /* RX */
        g_pad_report[4] = 128;  /* RY */
        g_pad_report[5] = 0x08; /* dpad neutral */
    } else {
        g_pad_report[0] = 128;  /* X */
        g_pad_report[1] = 128;  /* Y */
        g_pad_report[2] = 128;  /* RX */
        g_pad_report[3] = 128;  /* RY */
        g_pad_report[4] = 0x0F; /* hat = null */
    }
    g_pad_hat_x = 0;
    g_pad_hat_y = 0;
}

static void pad_write_event(struct uhid_event *ev) {
    if (g_pad_fd < 0) return;
    pthread_mutex_lock(&g_pad_lock);
    if (write(g_pad_fd, ev, sizeof(*ev)) != (ssize_t) sizeof(*ev)) {
        LOGE("gamepad UHID write type=%u failed: %d", ev->type, errno);
    }
    pthread_mutex_unlock(&g_pad_lock);
}

static void pad_write_report(void) {
    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_INPUT2;
    ev.u.input2.size = (__u16) (g_pad_ds4 ? 64 : 7);
    memcpy(ev.u.input2.data, g_pad_report, ev.u.input2.size);
    pad_write_event(&ev);
}

/* generic：HID Button 1..15 → Linux BTN_* 的映射 */
static int pad_button_bit(int code) {
    switch (code) {
        case BTN_A:      return 0;
        case BTN_B:      return 1;
        case BTN_X:      return 3;
        case BTN_Y:      return 4;
        case BTN_TL:     return 6;
        case BTN_TR:     return 7;
        case BTN_TL2:    return 8;
        case BTN_TR2:    return 9;
        case BTN_SELECT: return 10;
        case BTN_START:  return 11;
        case BTN_THUMBL: return 13;  /* HID button 14 */
        case BTN_THUMBR: return 14;  /* HID button 15 = R3 */
        default:         return -1;
    }
}

static uint8_t pad_axis_u8(int value) {
    long v = (long) value + 32768L;
    if (v < 0) v = 0;
    if (v > 65535L) v = 65535L;
    return (uint8_t) ((v * 255L + 32767L) / 65535L);
}

/* HID hat：0=N, 1=NE, 2=E, 3=SE, 4=S, 5=SW, 6=W, 7=NW, 15=null */
static uint8_t pad_hat_value(void) {
    int x = g_pad_hat_x;
    int y = g_pad_hat_y;
    if (x == 0 && y == 0) return 15;
    if (x == 0 && y < 0) return 0;
    if (x > 0 && y < 0) return 1;
    if (x > 0 && y == 0) return 2;
    if (x > 0 && y > 0) return 3;
    if (x == 0 && y > 0) return 4;
    if (x < 0 && y > 0) return 5;
    if (x < 0 && y == 0) return 6;
    if (x < 0 && y < 0) return 7;
    return 15;
}

static void pad_hat_update(void) {
    g_pad_report[4] = (uint8_t) ((g_pad_report[4] & 0xF0) | (pad_hat_value() & 0x0F));
}

/* DS4 输入报告：byte 5 低 4 位十字键（8=松开），高 4 位 ABXY */
static uint8_t pad_ds4_hat_value(void) {
    if (g_pad_hat_x == 0 && g_pad_hat_y == 0) return 8;
    return pad_hat_value();
}

static void pad_ds4_hat_update(void) {
    g_pad_report[5] = (uint8_t) ((g_pad_report[5] & 0xF0) | (pad_ds4_hat_value() & 0x0F));
}

static void pad_ds4_button(int code, int down) {
    int byte = -1;
    int bit = -1;
    switch (code) {
        case BTN_A:      byte = 5; bit = 5; break; /* Cross */
        case BTN_B:      byte = 5; bit = 6; break; /* Circle */
        case BTN_X:      byte = 5; bit = 4; break; /* Square */
        case BTN_Y:      byte = 5; bit = 7; break; /* Triangle */
        case BTN_TL:     byte = 6; bit = 0; break; /* L1 */
        case BTN_TR:     byte = 6; bit = 1; break; /* R1 */
        case BTN_TL2:    byte = 6; bit = 2; break; /* L2 */
        case BTN_TR2:    byte = 6; bit = 3; break; /* R2 */
        case BTN_SELECT: byte = 6; bit = 4; break; /* Share */
        case BTN_START:  byte = 6; bit = 5; break; /* Options */
        case BTN_THUMBL: byte = 6; bit = 2; break; /* L3 */
        case BTN_THUMBR: byte = 6; bit = 3; break; /* R3 */
        default: return;
    }
    if (down) g_pad_report[byte] |= (uint8_t) (1 << bit);
    else g_pad_report[byte] &= (uint8_t) ~(1 << bit);
    if (code == BTN_TL2) g_pad_report[7] = down ? 255 : 0;
    if (code == BTN_TR2) g_pad_report[8] = down ? 255 : 0;
}

/* DS4 的 hid-sony 驱动会读 feature report；不回会 probe 失败。 */
static void *pad_event_thread(void *arg) {
    (void) arg;
    static const uint8_t mac[6] = {0x00, 0x11, 0x22, 0x33, 0x44, 0x55};
    while (g_pad_thread_run && g_pad_fd >= 0) {
        struct pollfd pfd;
        pfd.fd = g_pad_fd;
        pfd.events = POLLIN;
        pfd.revents = 0;
        int r = poll(&pfd, 1, 500);
        if (r <= 0) continue;
        struct uhid_event ev;
        ssize_t n = read(g_pad_fd, &ev, sizeof(ev));
        if (n <= 0) break;
        if (ev.type == UHID_GET_REPORT) {
            uint8_t data[64];
            memset(data, 0, sizeof(data));
            int rnum = ev.u.get_report.rnum;
            int size = 0;
            if (rnum == 0x81) {
                data[0] = 0x81;
                memcpy(data + 1, mac, sizeof(mac));
                size = 7;
            } else if (rnum == 0x01) {
                memcpy(data, g_pad_report, 64);
                size = 64;
            } else if (rnum == 0x02) {
                data[0] = 0x02;
                size = 37;
            } else if (rnum == 0x03 || rnum == 0x04) {
                data[0] = (uint8_t) rnum;
                size = 2;
            } else if (rnum == 0x12) {
                data[0] = 0x12;
                size = 16;
            } else if (rnum == 0xA3) {
                /* hid-sony 只是读固件信息；返回 0 也能过 probe */
                data[0] = 0xA3;
                size = 0;
            }
            struct uhid_event reply;
            memset(&reply, 0, sizeof(reply));
            reply.type = UHID_GET_REPORT_REPLY;
            reply.u.get_report_reply.id = ev.u.get_report.id;
            reply.u.get_report_reply.size = (__u16) size;
            memcpy(reply.u.get_report_reply.data, data, (size_t) size);
            pad_write_event(&reply);
        }
    }
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_com_skyfire_piano_inject_NativeGamepad_create0(JNIEnv *env, jobject thiz,
                                                    jstring deviceName, jint vendorId,
                                                    jint productId, jint deviceVersion,
                                                    jstring phys, jstring descriptor) {
    (void) thiz;
    if (g_pad_fd >= 0) return JNI_TRUE;

    const char *descStr = NULL;
    if (descriptor != NULL) descStr = (*env)->GetStringUTFChars(env, descriptor, NULL);
    int ds4 = (descStr != NULL && strcmp(descStr, "ds4") == 0);
    if (descStr != NULL) (*env)->ReleaseStringUTFChars(env, descriptor, descStr);

    int fd = open("/dev/uhid", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        LOGE("gamepad open /dev/uhid failed: %d", errno);
        return JNI_FALSE;
    }

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_CREATE2;
    copy_device_name(env, deviceName, (char *) ev.u.create2.name,
                     sizeof(ev.u.create2.name));
    const char *physStr = NULL;
    if (phys != NULL) physStr = (*env)->GetStringUTFChars(env, phys, NULL);
    const char *usePhys = (physStr != NULL && physStr[0] != '\0')
                              ? physStr
                              : "usb-0000:00:14.0-1/input0";
    strncpy((char *) ev.u.create2.phys, usePhys,
            sizeof(ev.u.create2.phys) - 1);
    if (physStr != NULL) (*env)->ReleaseStringUTFChars(env, phys, physStr);
    ev.u.create2.rd_size = (__u16) (ds4 ? sizeof(UHID_DS4_REPORT_DESC)
                                        : sizeof(UHID_PAD_REPORT_DESC));
    ev.u.create2.bus = BUS_USB;
    ev.u.create2.vendor = (__u16) (vendorId & 0xFFFF);
    ev.u.create2.product = (__u16) (productId & 0xFFFF);
    ev.u.create2.version = (__u16) (deviceVersion & 0xFFFF);
    memcpy(ev.u.create2.rd_data,
           ds4 ? UHID_DS4_REPORT_DESC : UHID_PAD_REPORT_DESC,
           ev.u.create2.rd_size);

    if (write(fd, &ev, sizeof(ev)) != (ssize_t) sizeof(ev)) {
        LOGE("gamepad UHID_CREATE2 failed: %d", errno);
        close(fd);
        return JNI_FALSE;
    }

    struct pollfd pfd;
    pfd.fd = fd;
    pfd.events = POLLIN;
    pfd.revents = 0;
    if (poll(&pfd, 1, 800) > 0) {
        struct uhid_event start_ev;
        ssize_t r = read(fd, &start_ev, sizeof(start_ev));
        if (r > 0) LOGE("gamepad UHID event type=%u", start_ev.type);
    }

    g_pad_ds4 = ds4;
    pad_init_report();
    g_pad_fd = fd;
    if (ds4) {
        g_pad_thread_run = 1;
        if (pthread_create(&g_pad_thread, NULL, pad_event_thread, NULL) != 0) {
            g_pad_thread_run = 0;
            LOGE("gamepad event thread create failed");
        }
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeGamepad_send0(JNIEnv *env, jobject thiz,
                                                  jint type, jint code, jint value) {
    (void) env;
    (void) thiz;
    if (g_pad_fd < 0) return;

    if (g_pad_ds4) {
        if (type == EV_KEY) {
            pad_ds4_button(code, value);
            pad_write_report();
            return;
        }
        if (type == EV_ABS) {
            switch (code) {
                case ABS_X:     g_pad_report[1] = pad_axis_u8(value); break;
                case ABS_Y:     g_pad_report[2] = pad_axis_u8(value); break;
                case ABS_RX:    g_pad_report[3] = pad_axis_u8(value); break;
                case ABS_RY:    g_pad_report[4] = pad_axis_u8(value); break;
                case ABS_HAT0X: g_pad_hat_x = value; pad_ds4_hat_update(); break;
                case ABS_HAT0Y: g_pad_hat_y = value; pad_ds4_hat_update(); break;
                default: return;
            }
            pad_write_report();
        }
        return;
    }

    if (type == EV_KEY) {
        int bit = pad_button_bit(code);
        if (bit < 0) return;
        int byte = 5 + (bit / 8);
        int mask = 1 << (bit % 8);
        if (value) g_pad_report[byte] |= (uint8_t) mask;
        else g_pad_report[byte] &= (uint8_t) ~mask;
        pad_write_report();
        return;
    }
    if (type == EV_ABS) {
        switch (code) {
            case ABS_X:    g_pad_report[0] = pad_axis_u8(value); break;
            case ABS_Y:    g_pad_report[1] = pad_axis_u8(value); break;
            case ABS_RX:   g_pad_report[2] = pad_axis_u8(value); break;
            case ABS_RY:   g_pad_report[3] = pad_axis_u8(value); break;
            case ABS_HAT0X: g_pad_hat_x = value; pad_hat_update(); break;
            case ABS_HAT0Y: g_pad_hat_y = value; pad_hat_update(); break;
            default: return;
        }
        pad_write_report();
    }
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeGamepad_releaseAll0(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (g_pad_fd < 0) return;
    pad_init_report();
    pad_write_report();
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeGamepad_destroy0(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (g_pad_fd < 0) return;

    g_pad_thread_run = 0;
    if (g_pad_ds4) {
        pthread_join(g_pad_thread, NULL);
    }

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_DESTROY;
    (void) write(g_pad_fd, &ev, sizeof(ev));
    close(g_pad_fd);
    g_pad_fd = -1;
    g_pad_ds4 = 0;
    pad_init_report();
}

