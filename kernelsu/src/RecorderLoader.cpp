#include <android/dlext.h>
#include <android/log.h>
#include <cstring>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include "dobby.h"
#include "lsplant.hpp"
#include "xdl.h"
#include "zygisk.hpp"

extern "C" void* zsound_art_symbol_prefix(void*, const char*);

namespace {
constexpr char kTarget[] = "com.android.ztescreenshot";
void trace(const char* stage) {
    int fd = open("/data/user/0/com.android.ztescreenshot/files/zsound-ksu-stage.txt",
            O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd >= 0) {
        (void)write(fd, stage, std::strlen(stage));
        close(fd);
    }
}

constexpr char kTag[] = "ZSoundKsu";
decltype(&lsplant::Hook) hook_method;
decltype(&lsplant::UnHook) unhook_method;
jclass activity_thread;
jmethodID current_application;

jobject hook(JNIEnv* env, jclass, jobject target, jobject listener, jobject callback) {
    return hook_method(env, target, listener, callback);
}

jboolean unhook(JNIEnv* env, jclass, jobject target) {
    return unhook_method(env, target);
}

jobject currentApplication(JNIEnv* env, jclass) {
    return env->CallStaticObjectMethod(activity_thread, current_application);
}

bool reportException(JNIEnv* env, const char* where) {
    if (!env->ExceptionCheck()) return false;
    __android_log_print(ANDROID_LOG_ERROR, kTag, "JNI failure at %s", where);
    env->ExceptionDescribe();
    env->ExceptionClear();
    return true;
}

template <typename T> T symbol(void* lib, const char* name) {
    return reinterpret_cast<T>(dlsym(lib, name));
}

class RecorderLoader final : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api* api, JNIEnv* env) override {
        api_ = api;
        env_ = env;
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs* args) override {
        if (args == nullptr || args->uid != 1000 || args->nice_name == nullptr) {
            unload();
            return;
        }
        const char* name = env_->GetStringUTFChars(args->nice_name, nullptr);
        if (name == nullptr) {
            reportException(env_, "process name");
            unload();
            return;
        }
        bool target = std::strcmp(name, kTarget) == 0;
        env_->ReleaseStringUTFChars(args->nice_name, name);
        if (!target) {
            unload();
            return;
        }
        int dir = api_->getModuleDir();
        if (dir < 0) return;
        dex_ = openat(dir, "recorder.dex", O_RDONLY | O_CLOEXEC);
        plant_ = openat(dir, "backend/liblsplant.so", O_RDONLY | O_CLOEXEC);
        close(dir);
        if (dex_ < 0 || plant_ < 0 || !api_->exemptFd(dex_) || !api_->exemptFd(plant_)) {
            closeFiles();
            __android_log_print(ANDROID_LOG_ERROR, kTag, "Module payload files unavailable");
        }
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs*) override {
        if (dex_ < 0 || plant_ < 0) return;
        trace("starting");
        if (!start()) __android_log_print(ANDROID_LOG_ERROR, kTag, "Audio hooks unavailable");
        closeFiles();
    }

    void preServerSpecialize(zygisk::ServerSpecializeArgs*) override { unload(); }

private:
    bool start() {
        android_dlextinfo options{};
        options.flags = ANDROID_DLEXT_USE_LIBRARY_FD;
        options.library_fd = plant_;
        auto* lib = android_dlopen_ext("libzsound_lsplant.so", RTLD_NOW | RTLD_LOCAL, &options);
        if (!lib) {
            __android_log_print(ANDROID_LOG_ERROR, kTag, "Load ART backend: %s", dlerror());
            return false;
        }
        auto init = symbol<decltype(&lsplant::Init)>(lib, "_ZN7lsplant2v24InitEP7_JNIEnvRKNS0_8InitInfoE");
        hook_method = symbol<decltype(&lsplant::Hook)>(lib, "_ZN7lsplant2v24HookEP7_JNIEnvP8_jobjectS4_S4_");
        unhook_method = symbol<decltype(&lsplant::UnHook)>(lib, "_ZN7lsplant2v26UnHookEP7_JNIEnvP8_jobject");
        if (!init || !hook_method || !unhook_method) { trace("backend symbols unavailable"); return false; }

        void* art = xdl_open("libart.so", XDL_DEFAULT);
        if (!art) { trace("libart unavailable"); return false; }
        lsplant::InitInfo config;
        config.inline_hooker = [](void* address, void* replacement) -> void* {
            dobby_dummy_func_t original = nullptr;
            return DobbyHook(address, reinterpret_cast<dobby_dummy_func_t>(replacement), &original) == 0
                    ? reinterpret_cast<void*>(original) : nullptr;
        };
        config.inline_unhooker = [](void* address) { return DobbyDestroy(address) == 0; };
        config.art_symbol_resolver = [art](std::string_view name) -> void* {
            std::string key(name);
            void* address = xdl_sym(art, key.c_str(), nullptr);
            return address != nullptr ? address : xdl_dsym(art, key.c_str(), nullptr);
        };
        config.art_symbol_prefix_resolver = [art](std::string_view prefix) {
            return zsound_art_symbol_prefix(art, std::string(prefix).c_str());
        };
        config.generated_class_name = "ZSoundHook_";
        config.generated_source_name = "ZSound";
        trace("initializing ART");
        if (!init(env_, config)) { trace("ART init rejected"); return false; }
        trace("ART ready");

        struct stat st{};
        if (fstat(dex_, &st) || st.st_size <= 0 || st.st_size > 1024 * 1024) return false;
        void* bytes = mmap(nullptr, st.st_size, PROT_READ, MAP_PRIVATE, dex_, 0);
        if (bytes == MAP_FAILED) return false;
        jobject buffer = env_->NewDirectByteBuffer(bytes, st.st_size);
        jclass loaderClass = env_->FindClass("dalvik/system/InMemoryDexClassLoader");
        jclass classLoader = env_->FindClass("java/lang/ClassLoader");
        if (reportException(env_, "DEX classes") || !buffer || !loaderClass || !classLoader) return false;
        auto ctor = env_->GetMethodID(loaderClass, "<init>", "(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V");
        auto system = env_->GetStaticMethodID(classLoader, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
        auto load = env_->GetMethodID(classLoader, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
        if (reportException(env_, "DEX loader methods") || !ctor || !system || !load) return false;
        jobject parent = env_->CallStaticObjectMethod(classLoader, system);
        if (reportException(env_, "getSystemClassLoader")) return false;
        jobject loader = env_->NewObject(loaderClass, ctor, buffer, parent);
        if (reportException(env_, "InMemoryDexClassLoader") || !loader) return false;
        jstring name = env_->NewStringUTF("dev.zrecord.integration.ZygiskEntry");
        auto entry = static_cast<jclass>(env_->CallObjectMethod(loader, load, name));
        if (reportException(env_, "loadClass") || !entry) return false;
        jclass threadClass = env_->FindClass("android/app/ActivityThread");
        current_application = threadClass ? env_->GetStaticMethodID(threadClass,
                "currentApplication", "()Landroid/app/Application;") : nullptr;
        if (reportException(env_, "currentApplication") || !current_application) {
            trace("Application lookup unavailable");
            return false;
        }
        activity_thread = static_cast<jclass>(env_->NewGlobalRef(threadClass));
        if (!activity_thread) return false;
        JNINativeMethod natives[]{
            {const_cast<char*>("hook"), const_cast<char*>("(Ljava/lang/reflect/Method;Ldev/zrecord/integration/ZygiskEntry$Callback;Ljava/lang/reflect/Method;)Ljava/lang/reflect/Method;"), reinterpret_cast<void*>(hook)},
            {const_cast<char*>("unhook"), const_cast<char*>("(Ljava/lang/reflect/Method;)Z"), reinterpret_cast<void*>(unhook)},
            {const_cast<char*>("currentApplication"), const_cast<char*>("()Landroid/app/Application;"), reinterpret_cast<void*>(currentApplication)}
        };
        const auto registered = env_->RegisterNatives(entry, natives, 3);
        if (reportException(env_, "RegisterNatives") || registered != JNI_OK) return false;
        auto install = env_->GetStaticMethodID(entry, "install", "()Z");
        if (reportException(env_, "entry method") || !install) return false;
        jboolean installed = env_->CallStaticBooleanMethod(entry, install);
        bool success = !reportException(env_, "install") && installed;
        trace(success ? "waiting for recorder context" : "Java bootstrap failed");
        return success;
    }

    void closeFiles() {
        if (dex_ >= 0) close(dex_);
        if (plant_ >= 0) close(plant_);
        dex_ = plant_ = -1;
    }
    void unload() { api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY); }
    zygisk::Api* api_ = nullptr;
    JNIEnv* env_ = nullptr;
    int dex_ = -1;
    int plant_ = -1;
};
}
REGISTER_ZYGISK_MODULE(RecorderLoader)
