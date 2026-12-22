// Compare the release build (including -ffast-math) with the PyTorch encoder.
// A straight swipe over four equally spaced keys takes exactly 4 ms per sample.
#include "swipekb/swipe_net.hpp"
#include <cmath>
#include <cstdio>

int main(int argc, char **argv) {
    swipekb::SwipeNet model;
    if (argc != 2 || !model.load(argv[1]) || model.steps() != 64) return 2;
    const swipekb::SwipeLayout layout({
        {U'a', .125f, .5f, .125f, .25f}, {U'b', .375f, .5f, .125f, .25f},
        {U'c', .625f, .5f, .125f, .25f}, {U'd', .875f, .5f, .125f, .25f}
    });
    swipekb::SwipeInput input;
    std::vector<float> scores;
    if (!model.buildInput({{.125f, .5f, 0}, {.875f, .5f, 252}}, layout, .5f, input)
        || !model.forward(input, scores) || scores.size() != 64 * 5) return 3;
    // Regenerate with reference_scores() in train_swipe.py after changing the weights.
    constexpr int steps[] = {0, 16, 32, 63};
    constexpr float expected[][5] = {
        {-12.994932f, -0.003034f, -5.802480f, -11.874275f, -14.479341f},
        {-0.000002f, -14.443111f, -13.291592f, -16.072918f, -18.408649f},
        {-0.000001f, -17.450626f, -14.774189f, -14.360171f, -16.730755f},
        {-11.084280f, -9.245984f, -5.772695f, -2.405294f, -0.098123f}
    };
    for (int i = 0; i < 4; ++i) {
        for (int j = 0; j < 5; ++j) {
            const float actual = scores[steps[i] * 5 + j];
            if (!(std::abs(actual - expected[i][j]) < .001f)) {
                std::fprintf(stderr, "Step %d, key %d, expected %f, got %f\n",
                             steps[i], j, expected[i][j], actual);
                return 1;
            }
        }
    }
    std::puts("20 reference scores passed");
}
