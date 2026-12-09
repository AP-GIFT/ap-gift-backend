package com.apgift.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class SlugsTest {

    @Test
    void makesUrlFriendlyUniqueSlugs() {
        assertThat(Slugs.of("3.5 Feet Teddy Bear", 140)).isEqualTo("3-5-feet-teddy-bear");
        assertThat(Slugs.of("Café  Crème!!", 140)).isEqualTo("cafe-creme");
        assertThat(Slugs.of("***", 140)).isEqualTo("item");
        Set<String> taken = Set.of("gift-box", "gift-box-2");
        assertThat(Slugs.unique("Gift Box", 140, taken::contains)).isEqualTo("gift-box-3");
    }
}
