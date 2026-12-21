// JNI glue that starts nodejs-mobile's embedded Node.js runtime.
// Based on the nodejs-mobile Android sample (MIT).
#include <jni.h>
#include <string>
#include <vector>
#include <cstdlib>
#include <cstring>
#include <pthread.h>
#include <unistd.h>
#include <android/log.h>

#include "node.h"

namespace {

int pipeStdout[2];
int pipeStderr[2];
pthread_t threadStdout;
pthread_t threadStderr;
const char *TAG = "NODEJS";

void *forwardPipe(void *arg) {
    int fd = *static_cast<int *>(arg);
    int prio = (fd == pipeStderr[0]) ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO;
    char buffer[2048];
    ssize_t size;
    while ((size = read(fd, buffer, sizeof(buffer) - 1)) > 0) {
        if (buffer[size - 1] == '\n') size--;
        buffer[size] = 0;
        // stdout/stderr are process-wide, so GPU-driver chatter lands here too; drop it.
        if (strncmp(buffer, "s_gl", 4) == 0) continue;
        __android_log_write(prio, TAG, buffer);
    }
    return nullptr;
}

void startRedirectingStdoutStderr() {
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    pipe(pipeStdout);
    pipe(pipeStderr);
    dup2(pipeStdout[1], STDOUT_FILENO);
    dup2(pipeStderr[1], STDERR_FILENO);
    pthread_create(&threadStdout, nullptr, forwardPipe, &pipeStdout[0]);
    pthread_create(&threadStderr, nullptr, forwardPipe, &pipeStderr[0]);
    pthread_detach(threadStdout);
    pthread_detach(threadStderr);
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_io_betterstremio_tv_NodeRunner_nativeSetEnv(JNIEnv *env, jobject, jstring jkey, jstring jvalue) {
    const char *key = env->GetStringUTFChars(jkey, nullptr);
    const char *value = env->GetStringUTFChars(jvalue, nullptr);
    setenv(key, value, 1);
    env->ReleaseStringUTFChars(jkey, key);
    env->ReleaseStringUTFChars(jvalue, value);
}

extern "C" JNIEXPORT jint JNICALL
Java_io_betterstremio_tv_NodeRunner_nativeStartNode(JNIEnv *env, jobject, jobjectArray arguments) {
    // node::Start expects argv in one contiguous buffer.
    jsize argc = env->GetArrayLength(arguments);
    std::vector<std::string> args;
    size_t total = 0;
    for (jsize i = 0; i < argc; i++) {
        auto jstr = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *chars = env->GetStringUTFChars(jstr, nullptr);
        args.emplace_back(chars);
        total += strlen(chars) + 1;
        env->ReleaseStringUTFChars(jstr, chars);
        env->DeleteLocalRef(jstr);
    }

    char *argsBuffer = static_cast<char *>(calloc(total, sizeof(char)));
    std::vector<char *> argv(argc);
    char *cursor = argsBuffer;
    for (jsize i = 0; i < argc; i++) {
        size_t len = args[i].size();
        memcpy(cursor, args[i].c_str(), len);
        cursor[len] = 0;
        argv[i] = cursor;
        cursor += len + 1;
    }

    startRedirectingStdoutStderr();
    return jint(node::Start(argc, argv.data()));
}
