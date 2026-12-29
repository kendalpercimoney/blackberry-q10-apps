/* Java bindings: com.q10.gbc.Core */
#include <jni.h>
#include "core.h"
#include "sound.h"
#include "../engine/hw.h"
#define F(r, n) JNIEXPORT r JNICALL Java_com_q10_gbc_Core_##n

F(jint, load)(JNIEnv *e, jclass c, jbyteArray rom, jint rate) {
    jsize n = (*e)->GetArrayLength(e, rom);
    jbyte *p = (*e)->GetByteArrayElements(e, rom, 0);
    if (!p) return -20;
    int rc = core_load((const uint8_t *)p, n, rate);
    (*e)->ReleaseByteArrayElements(e, rom, p, JNI_ABORT);
    return rc;
}
F(jint, run)(JNIEnv *e, jclass c, jint pad, jboolean draw, jshortArray out) {
    int n = core_run(pad, draw), cap = (*e)->GetArrayLength(e, out);
    if (n > cap) n = cap;
    (*e)->SetShortArrayRegion(e, out, 0, n, core_audio);
    return n;
}
F(jboolean, copyFrame)(JNIEnv *e, jclass c, jobject buf) {
    void *p = (*e)->GetDirectBufferAddress(e, buf);
    return p && (*e)->GetDirectBufferCapacity(e, buf) >= FB_BYTES && core_copy_frame(p);
}
#define FILEFN(name, call) F(jint, name)(JNIEnv *e, jclass c, jstring s, jint now) { \
    const char *p = (*e)->GetStringUTFChars(e, s, 0); if (!p) return -20; \
    int rc = call(p, (uint32_t)now); (*e)->ReleaseStringUTFChars(e, s, p); return rc; }
FILEFN(saveSram, core_save_sram)
FILEFN(loadSram, core_load_sram)
FILEFN(saveState, core_save_state)
FILEFN(loadState, core_load_state)
F(jboolean, unsaved)(JNIEnv *e, jclass c) { return core_unsaved() != 0; }
F(void, advanceClock)(JNIEnv *e, jclass c, jint seconds) { core_advance_clock((uint32_t)seconds); }
F(void, reset)(JNIEnv *e, jclass c) { core_reset(); }
F(void, setPalette)(JNIEnv *e, jclass c, jint p) { gnuboy_set_palette(p); }

/* com.q10.gbc.Sound */
#define S(r, n) JNIEXPORT r JNICALL Java_com_q10_gbc_Sound_##n
S(jint, open)(JNIEnv *e, jclass c) { return sound_open(); }
S(jint, write)(JNIEnv *e, jclass c, jshortArray a, jint n) {
    jshort *p = (*e)->GetShortArrayElements(e, a, 0);
    if (!p) return -20;
    int r = sound_write(p, n);
    (*e)->ReleaseShortArrayElements(e, a, p, JNI_ABORT);
    return r;
}
S(jint, queued)(JNIEnv *e, jclass c) { return sound_queued(); }
S(jint, breaks)(JNIEnv *e, jclass c) { return sound_breaks(); }
S(void, close)(JNIEnv *e, jclass c) { sound_close(); }
