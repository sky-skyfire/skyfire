#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <linux/input.h>
#include <dirent.h>
#include <poll.h>
#include <stdint.h>

/*
 * 音量键监听 / 拦截，只做安全调用：
 *  - 扫描 /dev/input/event*，按 EV_KEY 能力找带音量键的设备，节点号不写死；
 *  - 要拦截（grab）时，先看这个设备的按键集合；除了 KEY_VOLUMEUP/DOWN 还有别的键
 *    （电源、相机、鼠标键等）就拒绝 grab，退回只读监听，避免吞掉别的键；
 *  - 设备只在确实带音量键时才打开；没有设备、权限不够、SELinux 拦截都只返回失败，
 *    由上层决定回退到无障碍，不会去动系统输入栈。
 */

#define SKY_KEY_MAX_DEV 8

static int g_key_fds[SKY_KEY_MAX_DEV];
static int g_key_n = 0;
static int g_key_grabbed = 0;
static char g_key_info[256];

static int sky_key_bit(const uint8_t *bits, int code) {
    return (bits[code >> 3] >> (code & 7)) & 1;
}

/* 除了音量键之外还带哪些键；返回数量，csv 里列前几个，方便告诉用户为什么没拦截 */
static int sky_key_others(const uint8_t *bits, char *csv, size_t csv_size) {
    int n = 0;
    size_t off = 0;
    if (csv_size > 0) csv[0] = '\0';
    for (int c = 1; c <= KEY_MAX; c++) {
        if (c == KEY_VOLUMEUP || c == KEY_VOLUMEDOWN) continue;
        if (!sky_key_bit(bits, c)) continue;
        n++;
        if (off + 8 < csv_size) {
            off += (size_t) snprintf(csv + off, csv_size - off, "%d,", c);
        }
    }
    return n;
}

static void sky_keys_close_all(void) {
    for (int i = 0; i < g_key_n; i++) {
        if (g_key_fds[i] >= 0) close(g_key_fds[i]);
        g_key_fds[i] = -1;
    }
    g_key_n = 0;
    g_key_grabbed = 0;
}

JNIEXPORT jboolean JNICALL
Java_com_skyfire_piano_inject_NativeKeys_open0(JNIEnv *env, jclass clazz, jboolean wantGrab) {
    (void) env;
    (void) clazz;
    sky_keys_close_all();
    g_key_info[0] = '\0';

    DIR *dir = opendir("/dev/input");
    if (dir == NULL) {
        snprintf(g_key_info, sizeof(g_key_info), "no-dev-input:%d", errno);
        return JNI_FALSE;
    }

    int saw_volume = 0;
    int denied = 0;
    struct dirent *e;
    while ((e = readdir(dir)) != NULL && g_key_n < SKY_KEY_MAX_DEV) {
        if (strncmp(e->d_name, "event", 5) != 0) continue;
        char path[80];
        snprintf(path, sizeof(path), "/dev/input/%s", e->d_name);

        int rfd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (rfd < 0) {
            denied++;
            continue;
        }
        uint8_t evbits[(EV_MAX + 8) / 8];
        uint8_t keybits[(KEY_MAX + 8) / 8];
        memset(evbits, 0, sizeof(evbits));
        memset(keybits, 0, sizeof(keybits));
        if (ioctl(rfd, EVIOCGBIT(0, sizeof(evbits)), evbits) < 0 ||
            !sky_key_bit(evbits, EV_KEY) ||
            ioctl(rfd, EVIOCGBIT(EV_KEY, sizeof(keybits)), keybits) < 0 ||
            (!sky_key_bit(keybits, KEY_VOLUMEUP) && !sky_key_bit(keybits, KEY_VOLUMEDOWN))) {
            close(rfd);
            continue;
        }
        saw_volume++;

        int fd = rfd;
        int grabbed = 0;
        char note[160];
        note[0] = '\0';

        if (wantGrab) {
            char extra[128];
            int others = sky_key_others(keybits, extra, sizeof(extra));
            if (others > 0) {
                /* 和电源/鼠标等共用设备：grab 会一起吞掉，拒绝 */
                snprintf(note, sizeof(note), "unsafe:%s", extra);
            } else {
                int gfd = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
                if (gfd < 0) {
                    snprintf(note, sizeof(note), "grab-open-denied:%d", errno);
                } else if (ioctl(gfd, EVIOCGRAB, 1) < 0) {
                    snprintf(note, sizeof(note), "grab-ioctl-denied:%d", errno);
                    close(gfd);
                } else {
                    close(rfd);
                    fd = gfd;
                    grabbed = 1;
                    g_key_grabbed = 1;
                    snprintf(note, sizeof(note), "grabbed");
                }
            }
        }

        g_key_fds[g_key_n++] = fd;
        if (g_key_info[0] == '\0') {
            snprintf(g_key_info, sizeof(g_key_info), "%s %s%s",
                     e->d_name, grabbed ? "grab=1 " : "grab=0 ", note);
        }
    }
    closedir(dir);

    if (g_key_n == 0) {
        if (denied > 0) snprintf(g_key_info, sizeof(g_key_info), "open-denied:%d", denied);
        else if (saw_volume == 0) snprintf(g_key_info, sizeof(g_key_info), "no-volume-device");
        return JNI_FALSE;
    }
    if (g_key_info[0] == '\0') snprintf(g_key_info, sizeof(g_key_info), "volume-device");
    return JNI_TRUE;
}

/* 返回 (KEY_VOLUMEUP ? 0x100 : 0) | (按下 ? 1 : 0)；-1 超时，-2 设备全掉，-3 没打开 */
JNIEXPORT jint JNICALL
Java_com_skyfire_piano_inject_NativeKeys_poll0(JNIEnv *env, jclass clazz, jint timeoutMs) {
    (void) env;
    (void) clazz;
    if (g_key_n <= 0) return -3;

    struct pollfd pfds[SKY_KEY_MAX_DEV];
    int map[SKY_KEY_MAX_DEV];
    int n = 0;
    for (int i = 0; i < g_key_n; i++) {
        if (g_key_fds[i] < 0) continue;
        pfds[n].fd = g_key_fds[i];
        pfds[n].events = POLLIN;
        pfds[n].revents = 0;
        map[n] = i;
        n++;
    }
    if (n == 0) return -2;

    int r = poll(pfds, (nfds_t) n, (int) timeoutMs);
    if (r <= 0) return -1;

    for (int p = 0; p < n; p++) {
        if (!(pfds[p].revents & POLLIN)) continue;
        struct input_event evs[8];
        ssize_t got;
        while ((got = read(pfds[p].fd, evs, sizeof(evs))) > 0) {
            ssize_t count = got / (ssize_t) sizeof(struct input_event);
            for (ssize_t k = 0; k < count; k++) {
                if (evs[k].type != EV_KEY) continue;
                if (evs[k].code != KEY_VOLUMEUP && evs[k].code != KEY_VOLUMEDOWN) continue;
                if (evs[k].value == 2) continue; /* 长按重复不要 */
                int code = evs[k].code == KEY_VOLUMEUP ? 0x100 : 0;
                return code | (evs[k].value != 0 ? 1 : 0);
            }
        }
        if (got < 0 && errno != EAGAIN && errno != EINTR) {
            close(pfds[p].fd);
            g_key_fds[map[p]] = -1;
        }
    }
    return -1;
}

JNIEXPORT jstring JNICALL
Java_com_skyfire_piano_inject_NativeKeys_info0(JNIEnv *env, jclass clazz) {
    (void) clazz;
    if (g_key_info[0] == '\0') return (*env)->NewStringUTF(env, "idle");
    return (*env)->NewStringUTF(env, g_key_info);
}

JNIEXPORT jboolean JNICALL
Java_com_skyfire_piano_inject_NativeKeys_isGrabbed0(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return g_key_grabbed ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_skyfire_piano_inject_NativeKeys_close0(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    sky_keys_close_all();
    g_key_info[0] = '\0';
}
