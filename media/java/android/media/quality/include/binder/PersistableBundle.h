#pragma once
#include_next <binder/PersistableBundle.h>

#include <string>

namespace android {
namespace os {
inline std::string toString(const PersistableBundle& /*bundle*/) {
    return "<PersistableBundle>";
}
} // namespace os
} // namespace android
