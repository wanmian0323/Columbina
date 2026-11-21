#pragma once
#include <array>
#include <cstdint>

// This state machine runs exclusively on the game callback. Each changed value
// belongs to a specific live object/generation, never to a cached raw pointer.
namespace KeyboardMouse {
enum Field { KeyboardEnabled, MouseEnabled, KeyboardAssigned, MouseAssigned, Profile, Count };
constexpr int keyboardMouseMode = 2; // Verified native cursor/sensitivity/rule-set branches.
constexpr int desktopLayout = 1; // Native Android/desktop/PS platform selection and callers.
constexpr int profile(int layout, int mode) { return (layout << 2) | mode; }
constexpr int desktopProfile = profile(desktopLayout, keyboardMouseMode);
constexpr int target(Field field) { return field == Profile ? desktopProfile : 1; }
struct Value {
  uintptr_t object = 0, owner = 0;
  int generation = 0, value = 0;
  bool valid = false;
  uintptr_t context = 0;
};
inline bool sameOwner(const Value& a, const Value& b) {
  return a.valid && b.valid && a.object == b.object &&
         a.owner == b.owner && a.generation == b.generation && a.context == b.context;
}
enum class Readiness {
  Unknown, Ready, Library, Abi, Input, Keyboard, Mouse, Assignment, Manager,
  Backend, Player, Ui, UiCollections, Events, Pool, LocalManager, LocalData, Cursor,
  Profile, Scene
};
inline Readiness fieldReadiness(Field field) {
  return field == KeyboardEnabled ? Readiness::Keyboard :
         field == MouseEnabled ? Readiness::Mouse :
         field == Profile ? Readiness::Profile : Readiness::Assignment;
}
struct Frame {
  std::array<Value, Count> values{};
  bool supported = false, ready = false;
  Readiness reason = Readiness::Unknown;
};
enum class Status { Off, On, Unsupported, NotReady, Unauthorized, Failed, Changed, Restoring };

class Session {
  std::array<Value, Count> original_{};
  std::array<Value, Count> applied_{};
  std::array<bool, Count> dirty_{};
  bool active_ = false;
  Status status_ = Status::Off, afterRestore_ = Status::Off;
  Readiness reason_ = Readiness::Unknown;

  bool dirty() const {
    for (bool value : dirty_) if (value) return true;
    return false;
  }
  template<class Api> void restore(Api& api) {
    // Restore layout and mode together before disabling any input devices.
    for (int i = Profile; i >= 0; --i) {
      if (!dirty_[i]) continue;
      auto frame = api.inspect();
      const auto& current = frame.values[i];
      if (!current.valid) break;
      if (!sameOwner(current, original_[i]) || current.value != applied_[i].value) {
        // A new object or a later game setting owns this value now.
        dirty_[i] = false;
        continue;
      }
      if (current.value == original_[i].value) { dirty_[i] = false; continue; }
      api.write(Field(i), current, original_[i].value);
      auto after = api.inspect().values[i];
      if (!after.valid) break;
      if (sameOwner(after, original_[i]) && after.value != original_[i].value) {
        // A full UI swap can stop between changing its layout and input mode.
        applied_[i] = after;
        break;
      }
      dirty_[i] = false;
    }
    status_ = dirty() ? Status::Restoring : afterRestore_;
  }
public:
  bool active() const { return active_; }
  bool pending() const { return !active_ && dirty(); }
  bool hasWork() const { return active_ || dirty(); }
  Status status() const { return status_; }
  Readiness reason() const { return reason_; }

  template<class Api> void disable(Api& api, Status result = Status::Off) {
    active_ = false;
    afterRestore_ = result;
    restore(api);
  }
  template<class Api> void enable(Api& api, bool allowed) {
    if (!allowed) { disable(api, Status::Unauthorized); return; }
    if (active_) return;
    if (dirty()) { restore(api); return; }
    auto frame = api.inspect();
    reason_ = frame.reason;
    if (!frame.supported) { status_ = Status::Unsupported; return; }
    if (!frame.ready) { status_ = Status::NotReady; return; }
    for (int i = 0; i < Count; ++i) {
      if (!frame.values[i].valid) {
        reason_ = fieldReadiness(Field(i));
        status_ = Status::NotReady;
        return;
      }
    }
    original_ = frame.values;
    for (int i = 0; i < Count; ++i) {
      auto current = api.inspect().values[i];
      if (!sameOwner(current, original_[i]) || current.value != original_[i].value) {
        disable(api, Status::Changed);
        return;
      }
      if (current.value == target(Field(i))) continue;
      // Record ownership before calling: an API may change state then fail.
      dirty_[i] = true;
      applied_[i] = current;
      applied_[i].value = target(Field(i));
      bool written = api.write(Field(i), current, target(Field(i)));
      auto after = api.inspect().values[i];
      if (sameOwner(after, current)) applied_[i] = after;
      if (!written) {
        disable(api, Status::Failed);
        return;
      }
    }
    frame = api.inspect();
    for (int i = 0; i < Count; ++i) {
      if (!sameOwner(frame.values[i], original_[i]) ||
          frame.values[i].value != target(Field(i))) {
        disable(api, Status::Failed);
        return;
      }
    }
    active_ = true;
    status_ = Status::On;
  }
  template<class Api> void tick(Api& api, bool allowed) {
    if (!active_) { if (dirty()) restore(api); return; }
    if (!allowed) { disable(api, Status::Unauthorized); return; }
    auto frame = api.inspect();
    for (int i = 0; i < Count; ++i) {
      if (!sameOwner(frame.values[i], original_[i]) ||
          frame.values[i].value != target(Field(i))) {
        disable(api, Status::Changed);
        return;
      }
    }
  }
};

inline const char* readinessText(Readiness reason) {
  switch (reason) {
    case Readiness::Library: return "游戏模块加载中，请稍候重试";
    case Readiness::Abi: return "此游戏版本尚未适配键鼠";
    case Readiness::Input: return "等待游戏输入系统初始化";
    case Readiness::Keyboard: return "键盘状态读取失败，请重新连接后重试";
    case Readiness::Mouse: return "鼠标状态读取失败，请重新连接后重试";
    case Readiness::Assignment: return "等待游戏加载键鼠按键配置";
    case Readiness::Manager: return "游戏输入管理器未就绪";
    case Readiness::Backend: return "游戏输入接口未就绪";
    case Readiness::Player: return "等待游戏输入玩家加载";
    case Readiness::Ui: return "等待游戏界面加载";
    case Readiness::UiCollections: return "等待游戏界面组件加载";
    case Readiness::Events: return "等待游戏事件系统加载";
    case Readiness::Pool: return "布局切换接口检查未通过";
    case Readiness::LocalManager: return "等待游戏本地设置加载";
    case Readiness::LocalData: return "游戏本地设置数据未就绪";
    case Readiness::Cursor: return "鼠标接口检查未通过";
    case Readiness::Profile: return "游戏布局和输入状态读取失败";
    case Readiness::Scene: return "等待场景角色加载，请稍候重试";
    default: return "输入状态读取失败，请稍候重试";
  }
}
inline const char* statusText(Status status, Readiness reason = Readiness::Unknown) {
  switch (status) {
    case Status::Off: return "已关闭，已恢复本次修改";
    case Status::On: return "已切换端游键鼠布局";
    case Status::Unsupported: return "此游戏版本尚未适配键鼠";
    case Status::NotReady: return readinessText(reason);
    case Status::Unauthorized: return "输入不可用，键鼠已关闭";
    case Status::Failed: return "切换未通过检查，已恢复本次修改";
    case Status::Changed: return "游戏输入状态已变化，键鼠已关闭";
    case Status::Restoring: return "等待输入恢复就绪，正在恢复原设置";
  }
  return "";
}
}
