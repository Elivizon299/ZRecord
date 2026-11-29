#include <android/log.h>
#include <cstring>
#include "zygisk.hpp"

namespace {
constexpr char kTarget[] = "com.android.ztescreenshot";
constexpr int kSystemUid = 1000;

class RecorderLoader final : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api* api, JNIEnv* env) override {
        api_ = api;
        env_ = env;
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs* args) override {
        target_ = false;
        if (args != nullptr && args->uid == kSystemUid && args->nice_name != nullptr) {
            const char* name = env_->GetStringUTFChars(args->nice_name, nullptr);
            if (name != nullptr) {
                target_ = std::strcmp(name, kTarget) == 0;
                env_->ReleaseStringUTFChars(args->nice_name, name);
            }
        }
        if (!target_) unload();
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs*) override {
        if (target_)
            __android_log_print(ANDROID_LOG_INFO, "ZSoundKsu", "Recorder process selected");
    }

    void preServerSpecialize(zygisk::ServerSpecializeArgs*) override { unload(); }

private:
    void unload() { api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY); }
    zygisk::Api* api_ = nullptr;
    JNIEnv* env_ = nullptr;
    bool target_ = false;
};
} // namespace

REGISTER_ZYGISK_MODULE(RecorderLoader)
