#pragma once
#include <array>
#include <cstddef>
#include <cstring>
#include "graphics_settings.h"

namespace GraphicsSettings {
// CameraStateData is an unboxed value type. ARM64 passes this 0x168-byte
// argument indirectly; x1 points to Fov itself, not to an IL2CPP object header.
inline constexpr size_t cameraStateSize = 0x168;
inline constexpr size_t cameraStateFovOffset = 0x00;
inline constexpr size_t cameraStateNearClipOffset = 0x08;
inline constexpr size_t cameraStateDutchOffset = 0x10;

class CameraStateOverride {
  alignas(16) std::array<unsigned char, cameraStateSize> copy_{};
  void* original_;
  bool active_ = false;
  double requested_ = 0;
public:
  CameraStateOverride(void* source, Settings settings) : original_(source) {
    if (!source || !settings.fovEnabled) return;
    std::memcpy(&requested_, static_cast<unsigned char*>(source) + cameraStateFovOffset,
        sizeof requested_);
    if (!std::isfinite(requested_) || requested_ < 1.0 || requested_ > 179.0) return;
    std::memcpy(copy_.data(), source, copy_.size());
    double target = sanitize(settings).fov;
    std::memcpy(copy_.data() + cameraStateFovOffset, &target, sizeof target);
    active_ = true;
  }
  bool active() const { return active_; }
  double requested() const { return requested_; }
  void* argument() { return active_ ? copy_.data() : original_; }
};
}
