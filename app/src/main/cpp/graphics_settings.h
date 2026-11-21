#pragma once
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <mutex>

namespace GraphicsSettings {
inline constexpr float defaultFov = 75.f;
inline constexpr int defaultFps = 165;

struct Camera {
  uintptr_t object = 0;
  uintptr_t native = 0;
  bool valid = false;
};

inline uintptr_t address(uintptr_t value) {
  return value & 0x00ffffffffffffffULL;
}

inline bool sameCamera(const Camera& left, const Camera& right) {
  return left.valid && right.valid && address(left.object) == address(right.object) &&
      address(left.native) == address(right.native);
}

inline bool reasonableFov(float value) {
  return std::isfinite(value) && value >= 1.f && value <= 179.f;
}

inline bool closeFov(float left, float right) {
  return std::isfinite(left) && std::isfinite(right) && std::fabs(left - right) <= .01f;
}

inline bool reasonableFps(int value) {
  return value >= -1 && value <= 1000;
}

struct Settings {
  bool fovEnabled = false;
  float fov = defaultFov;
  bool fpsEnabled = false;
  int fps = defaultFps;
  uint64_t revision = 0;
};

inline Settings sanitize(Settings value) {
  value.fov = std::isfinite(value.fov) ?
      std::clamp(value.fov, 30.f, 120.f) : defaultFov;
  value.fps = std::clamp(value.fps, 30, 165);
  return value;
}

// JNI publishes a complete snapshot with a small seqlock. The game callback
// is the only owner of Camera objects and the restoration state machine.
class Configuration {
  std::atomic<uint64_t> sequence_{0};
  std::atomic<bool> fovEnabled_{false}, fpsEnabled_{false};
  std::atomic<float> fov_{defaultFov};
  std::atomic<int> fps_{defaultFps};
public:
  void set(bool fovEnabled, float fov, bool fpsEnabled, int fps) {
    Settings value = sanitize({fovEnabled, fov, fpsEnabled, fps, 0});
    sequence_.fetch_add(1, std::memory_order_acq_rel);
    fovEnabled_.store(value.fovEnabled, std::memory_order_relaxed);
    fov_.store(value.fov, std::memory_order_relaxed);
    fpsEnabled_.store(value.fpsEnabled, std::memory_order_relaxed);
    fps_.store(value.fps, std::memory_order_relaxed);
    sequence_.fetch_add(1, std::memory_order_release);
  }
  Settings snapshot() const {
    Settings result;
    for (;;) {
      auto before = sequence_.load(std::memory_order_acquire);
      if (before & 1) continue;
      result.fovEnabled = fovEnabled_.load(std::memory_order_relaxed);
      result.fov = fov_.load(std::memory_order_relaxed);
      result.fpsEnabled = fpsEnabled_.load(std::memory_order_relaxed);
      result.fps = fps_.load(std::memory_order_relaxed);
      auto after = sequence_.load(std::memory_order_acquire);
      if (before == after) {
        result.revision = after;
        return result;
      }
    }
  }
};

class Controller {
  mutable std::mutex mutex_;
  Settings settings_{};
  bool configured_ = false;
  Camera fovOwner_{};
  float originalFov_ = 0, appliedFov_ = 0;
  bool fovOwned_ = false;
  int originalFps_ = 0, appliedFps_ = 0;
  bool fpsOwned_ = false;

  void clearFov() {
    fovOwner_ = {};
    originalFov_ = appliedFov_ = 0;
    fovOwned_ = false;
  }

  template<class Api> bool restoreFov(Api& api) {
    if (!fovOwned_) return true;
    if (!api.alive(fovOwner_)) {
      clearFov();
      return true;
    }
    float current = 0;
    if (!api.fov(fovOwner_, current)) return false;
    if (!closeFov(current, appliedFov_)) {
      // A later game setting owns the value; never overwrite it with an old snapshot.
      clearFov();
      return true;
    }
    if (closeFov(current, originalFov_) ||
        api.setFov(fovOwner_, current, originalFov_)) {
      clearFov();
      return true;
    }
    return false;
  }

  template<class Api> void updateFov(Api& api, const Settings& effective) {
    Camera current = api.mainCamera();
    if (fovOwned_ && !sameCamera(current, fovOwner_) && !restoreFov(api)) return;
    if (!effective.fovEnabled) {
      restoreFov(api);
      return;
    }
    if (!current.valid) return;
    if (!fovOwned_) {
      float value = 0;
      if (!api.fov(current, value) || !reasonableFov(value)) return;
      fovOwner_ = current;
      originalFov_ = appliedFov_ = value;
      fovOwned_ = true;
    }
    if (!sameCamera(current, fovOwner_)) return;
    float value = 0;
    if (!api.fov(fovOwner_, value) || !reasonableFov(value)) return;
    if (closeFov(value, effective.fov)) {
      appliedFov_ = effective.fov;
      return;
    }
    if (api.setFov(fovOwner_, value, effective.fov))
      appliedFov_ = effective.fov;
  }

  template<class Api> bool restoreFps(Api& api) {
    if (!fpsOwned_) return true;
    int current = 0;
    if (!api.fps(current)) return false;
    if (current != appliedFps_) {
      fpsOwned_ = false;
      return true;
    }
    if (current == originalFps_ || api.restoreFps(current, originalFps_)) {
      fpsOwned_ = false;
      return true;
    }
    return false;
  }

  template<class Api> void updateFps(Api& api) {
    if (!settings_.fpsEnabled) {
      restoreFps(api);
      return;
    }
    int current = 0;
    if (!api.fps(current) || !reasonableFps(current)) return;
    if (!fpsOwned_) {
      originalFps_ = appliedFps_ = current;
      fpsOwned_ = true;
    }
    if (current == settings_.fps) {
      appliedFps_ = settings_.fps;
      return;
    }
    if (api.setFps(current, settings_.fps))
      appliedFps_ = settings_.fps;
  }

public:
  bool fovOwned() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return fovOwned_;
  }
  bool fpsOwned() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return fpsOwned_;
  }
  bool hasWork(const Settings& incoming) const {
    std::lock_guard<std::mutex> lock(mutex_);
    return fovOwned_ || fpsOwned_ || incoming.fovEnabled || incoming.fpsEnabled;
  }

  // Camera systems commonly write their computed FOV after the module tick.
  // Intercepting the real Unity setter makes the fixed value win in that same
  // call while retaining the latest value requested by the game for restore.
  float interceptFov(const Camera& current, float requested, Settings incoming) {
    std::lock_guard<std::mutex> lock(mutex_);
    incoming = sanitize(incoming);
    if (!incoming.fovEnabled || !current.valid || !reasonableFov(requested))
      return requested;
    if (fovOwned_ && !sameCamera(current, fovOwner_)) return requested;
    if (!fovOwned_) {
      fovOwner_ = current;
      fovOwned_ = true;
    }
    // Calls made by this module use the saved original setter and never enter
    // this hook, so every intercepted value is the game's latest request.
    originalFov_ = requested;
    appliedFov_ = incoming.fov;
    return incoming.fov;
  }

  template<class Api> void update(Api& api, Settings incoming, bool fovPermitted = true) {
    std::lock_guard<std::mutex> lock(mutex_);
    incoming = sanitize(incoming);
    if (!configured_ || incoming.revision != settings_.revision) {
      settings_ = incoming;
      configured_ = true;
    }
    auto effective = settings_;
    effective.fovEnabled = effective.fovEnabled && fovPermitted;
    updateFov(api, effective);
    updateFps(api);
  }
};

struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr uintptr_t cameraMainRva = 0xc806d20;
inline constexpr uintptr_t cameraGetFovRva = 0xc8055f4;
inline constexpr uintptr_t cameraSetFovRva = 0xc805610;
// miHoYo's gameplay camera pipeline writes CameraStateData.Fov directly to
// the native Camera instead of calling Camera.set_fieldOfView.
inline constexpr uintptr_t cameraFlushStateRva = 0x7d7dae0;
inline constexpr uintptr_t applicationGetFpsRva = 0x8f40a8c;
inline constexpr uintptr_t applicationSetFpsRva = 0x8f40a98;
inline constexpr uintptr_t gameSetFpsRva = 0x9f19f10;
inline constexpr Entry entries[] = {
    {0xc806d20, 0x1609f8bd},
    {0xc8055f4, 0xb40000a0}, {0xc8055f8, 0xf9400808},
    {0xc805610, 0xb40001e0}, {0xc805614, 0xf9400808},
    {0x7d7dae0, 0xfc180fee}, {0x7d7dae4, 0x6d0133ed},
    {0x7d7db08, 0xaa0103f3}, {0x7d7db0c, 0xaa0003f4},
    {0x7d7dbe0, 0xfd400a6c},
    // Distinguish Dutch (+0x10) above from the unboxed Fov read below.
    {0x7d7de80, 0xfd400660}, {0x7d7de9c, 0xbd08a900},
    {0x7d7dea0, 0xfd400260}, {0x7d7debc, 0xbd057100},
    {0x7d7df0c, 0x52802d02}, {0xc805600, 0xbd457100},
    {0x8f40a8c, 0xf0063b28}, {0x8f40a90, 0xb944d900},
    {0x8f40a98, 0x16ecff4a},
    {0x9f19f10, 0xa9bf4ffe}, {0x9f19f14, 0x9005c668},
    {0x9f19f28, 0xb005c928}, {0x9f19f54, 0x97c09ad1},
};
}
