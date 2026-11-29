#include "RecordingTrackGain.h"
#include <cmath>

namespace zrecord {

float recordingTrackGain(std::string_view destination, PlaybackSource source,
                         float originalGain, const VolumeLevel* levels, uint32_t count) {
    if (destination != "system_record:mixp" || source.uid == 0 || levels == nullptr)
        return originalGain;

    for (uint32_t i = 0; i < count; ++i) {
        const VolumeLevel& level = levels[i];
        if (level.source.uid != source.uid || level.source.outputDevice != source.outputDevice)
            continue;
        if (std::isfinite(level.gain) && level.gain >= 0.0f && level.gain <= 1.0f)
            return originalGain * level.gain;
        break;
    }
    return originalGain;
}

} // namespace zrecord
