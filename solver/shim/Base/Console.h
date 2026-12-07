// Stand-in for FreeCAD's console: PlaneGCS only uses it for debug logging,
// which this app doesn't need. Every call does nothing.
#pragma once

namespace Base {

struct ConsoleStub {
    template <typename... Args> void Log(const char*, Args&&...) {}
    template <typename... Args> void Message(const char*, Args&&...) {}
    template <typename... Args> void Warning(const char*, Args&&...) {}
    template <typename... Args> void Error(const char*, Args&&...) {}
};

inline ConsoleStub& Console() {
    static ConsoleStub console;
    return console;
}

}  // namespace Base
