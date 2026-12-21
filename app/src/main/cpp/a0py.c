// `python3` in A0 Lite's shell (release fix R5): python.org's own command-line entry, as its own program. It ships
// as liba0py.so because Android runs an app's program only from the app's native library folder; A0Lite.prepare
// links python3 to it and sets PYTHONHOME (the library the app unpacked) and LD_LIBRARY_PATH (libpython3.14.so).
#include <Python.h>

int main(int argc, char **argv) {
    return Py_BytesMain(argc, argv);
}
