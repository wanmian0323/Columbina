#pragma once
#include <cstddef>
#include <cstdint>
namespace CurrentComponents {
template<class Memory> bool classIs(Memory& memory, uintptr_t object, const char* expected) {
  if (!object) return false;
  auto klass = memory.template value<uintptr_t>(object);
  auto name = memory.template value<uintptr_t>(klass + 0x50);
  char text[64]{};
  if (!memory.read(name, text, sizeof text)) return false;
  for (size_t i = 0; i < sizeof text; ++i) {
    if (text[i] != expected[i]) return false;
    if (!expected[i]) return true;
  }
  return false;
}
}
