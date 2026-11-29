#pragma once

#include <cstdint>
#include <string_view>

namespace zrecord {

// The caller must supply the original track UID and its actual output device.
// PatchTrack's own UID and Remote Submix's device are not valid substitutes.
struct PlaybackSource {
    uint32_t uid;
    uint32_t outputDevice;
};

struct VolumeLevel {
    PlaybackSource source;
    float gain;
};

// Call from the secondary output control path using a stable snapshot.
// The recorder's master volume remains independent of this per-track value.
float recordingTrackGain(std::string_view destination, PlaybackSource source,
                         float originalGain, const VolumeLevel* levels, uint32_t count);

} // namespace zrecord
