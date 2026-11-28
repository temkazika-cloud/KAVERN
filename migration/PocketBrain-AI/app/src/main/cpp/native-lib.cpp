#include <jni.h>
#include <string>

static std::string trim(const std::string& value) {
    const auto first = value.find_first_not_of(" \t\n\r");
    if (first == std::string::npos) return {};
    const auto last = value.find_last_not_of(" \t\n\r");
    return value.substr(first, last - first + 1);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pocketbrain_ai_BrainEngine_nativeNormalize(JNIEnv* env, jobject, jstring input) {
    if (input == nullptr) return env->NewStringUTF("");
    const char* chars = env->GetStringUTFChars(input, nullptr);
    if (chars == nullptr) return env->NewStringUTF("");
    const std::string result = trim(chars);
    env->ReleaseStringUTFChars(input, chars);
    return env->NewStringUTF(result.c_str());
}
