#pragma once
#include <array>
#include <cstddef>
#include <cstdint>
#include <string>

namespace InGameMenu {
struct Options {
  static constexpr size_t valueCount = 13;
  bool input = false, fovEnabled = false, fpsEnabled = false;
  bool follow = false, fog = false, eventCamera = false, uid = false, profileUid = false;
  bool instantTransmit = false;
  float sensitivity = 1.f, fov = 75.f;
  int fps = 165;
  void load(const float* values, size_t count);
  std::array<float, valueCount> pack(uint32_t revision) const;
};
struct Bounds {
  float left = 0, top = 0, right = 0, bottom = 0;
  bool contains(float x, float y) const;
};
struct State {
  Options options;
  uint32_t revision = 1;
  bool open = false;
  Bounds bounds;
  std::string status;
  float width = 0, height = 0;
};
// Requires a current ImGui context and an active frame; no game/GL calls.
void initializeStyle(float scale);
void draw(State& state, float width, float height, float scale);
}
