// Starts python.org's Python inside the app's process (PythonRuntime.runPython). The shape follows CPython's own
// Android test app (Android/testbed/app/src/main/c/main_activity.c): one PyConfig, Py_InitializeFromConfig, Py_RunMain.
#include <jni.h>
#include <Python.h>
#include <unistd.h>

static jint fail(JNIEnv *env, PyConfig *config, const char *message) {
    PyConfig_Clear(config);
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"),
                     message ? message : "Python did not start");
    return 1;
}

static PyStatus set_string(JNIEnv *env, PyConfig *config, wchar_t **field, jstring value) {
    const char *utf8 = (*env)->GetStringUTFChars(env, value, NULL);
    PyStatus status = PyConfig_SetBytesString(config, field, utf8);
    (*env)->ReleaseStringUTFChars(env, value, utf8);
    return status;
}

JNIEXPORT jint JNICALL Java_io_github_king0james0_a0pocket_python_PythonRuntime_runPython(
    JNIEnv *env, jobject thiz, jstring home, jstring cwd, jobjectArray args
) {
    PyConfig config;
    PyConfig_InitPythonConfig(&config);

    const char *cwd_utf8 = (*env)->GetStringUTFChars(env, cwd, NULL);
    int moved = chdir(cwd_utf8);
    (*env)->ReleaseStringUTFChars(env, cwd, cwd_utf8);
    if (moved != 0) return fail(env, &config, "Python: cannot enter its working folder");

    // PyConfig_SetBytesArgv comes first: the pre-initialization reads the command line. It copies the strings.
    jsize argc = (*env)->GetArrayLength(env, args);
    jstring items[argc];
    char *argv[argc];
    for (jsize i = 0; i < argc; i++) {
        items[i] = (jstring) (*env)->GetObjectArrayElement(env, args, i);
        argv[i] = (char *) (*env)->GetStringUTFChars(env, items[i], NULL);
    }
    PyStatus status = PyConfig_SetBytesArgv(&config, argc, argv);
    for (jsize i = 0; i < argc; i++) (*env)->ReleaseStringUTFChars(env, items[i], argv[i]);
    if (PyStatus_Exception(status)) return fail(env, &config, status.err_msg);

    status = set_string(env, &config, &config.home, home);
    if (PyStatus_Exception(status)) return fail(env, &config, status.err_msg);

    status = Py_InitializeFromConfig(&config);
    if (PyStatus_Exception(status)) return fail(env, &config, status.err_msg);
    PyConfig_Clear(&config);
    return Py_RunMain();
}
