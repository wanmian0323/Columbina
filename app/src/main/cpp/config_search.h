#pragma once
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>

// Only the bounded local reader from the tested adapter is needed here.
namespace ConfigSearch {
struct Memory {
  std::vector<std::pair<uintptr_t, uintptr_t>> ranges;
  std::vector<std::pair<uintptr_t, uintptr_t>> executableRanges;
  Memory() {
    FILE* file = std::fopen("/proc/self/maps", "r");
    if (!file) return;
    char line[1024];
    while (std::fgets(line, sizeof line, file)) {
      unsigned long long begin, end;
      char permissions[5]{};
      if (std::sscanf(line, "%llx-%llx %4s", &begin, &end, permissions) == 3 &&
          permissions[0] == 'r') {
        ranges.emplace_back(begin, end);
        if(permissions[2]=='x')executableRanges.emplace_back(begin,end);
      }
    }
    std::fclose(file);
  }
  bool executable(uintptr_t address,size_t size) const {
    if(address<65536||address>=(1ULL<<48)||size>65536||address+size<address)return false;
    auto it=std::upper_bound(executableRanges.begin(),executableRanges.end(),address,
        [](uintptr_t value,const auto& range){return value<range.first;});
    if(it==executableRanges.begin())return false;
    --it;return address>=it->first&&address+size<=it->second;
  }
  bool read(uintptr_t pointer, void* output, size_t size) {
    const uintptr_t address = pointer & 0x00ffffffffffffffULL;
    if (address < 65536 || address >= (1ULL << 48) || size > 65536 ||
        address + size < address) return false;
    auto it = std::upper_bound(ranges.begin(), ranges.end(), address,
        [](uintptr_t value, const auto& range) { return value < range.first; });
    if (it == ranges.begin()) return false;
    --it;
    if (address < it->first || address + size > it->second) return false;
    // Preserve the original tag for Android TBI/MTE heap access.
    std::memcpy(output, reinterpret_cast<const void*>(pointer), size);
    return true;
  }
  template<class T> T value(uintptr_t pointer) {
    T result{};
    read(pointer, &result, sizeof result);
    return result;
  }
};
}
