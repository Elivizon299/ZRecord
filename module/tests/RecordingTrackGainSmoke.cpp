#include "RecordingTrackGain.h"
#include <cassert>
#include <cmath>
#include <cstdio>
#include <limits>

int main() {
    using namespace zrecord;
    const VolumeLevel levels[]{
        {{10550, 0}, 0.0f},
        {{10550, 1}, 0.5f},
        {{10518, 0}, 1.0f},
        {{99999, 0}, std::numeric_limits<float>::quiet_NaN()}
    };
    auto gain = [&](std::string_view destination, PlaybackSource source) {
        return recordingTrackGain(destination, source, 0.8f, levels, 4);
    };
    assert(gain("system_record:mixp", {10550, 0}) == 0.0f);
    assert(gain("system_record:mixp", {10550, 1}) == 0.4f);
    assert(gain("system_record:mixp", {10518, 0}) == 0.8f);
    assert(gain("system_record:mixp", {1041, 0}) == 0.8f);
    assert(gain("system_record:mixp", {10550, 99}) == 0.8f);
    assert(gain("system_record:mixp", {99999, 0}) == 0.8f);
    assert(gain("speaker", {10550, 0}) == 0.8f);
    assert(gain("0", {10550, 0}) == 0.8f);
    std::puts("PASS: recorder-only gain, source UID/device isolation, missing level fallback");
}
