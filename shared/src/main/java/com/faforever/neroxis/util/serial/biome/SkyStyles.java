package com.faforever.neroxis.util.serial.biome;

import com.faforever.neroxis.util.vector.Vector3;

import java.util.List;

/**
 * The skies a biome can have
 */
public record SkyStyles(List<SkyStyle> skies) {

    /**
     * @param clouds amount of clouds, about 1 for a few wisps to 5 for a closed cover
     * @param haze   how far the color of the horizon reaches up, 1 is average
     * @param dust   how much of the color of the ground the air near the horizon takes on, 0 to 1
     * @param stars  number of stars
     */
    public record SkyStyle(String name, Vector3 horizon, Vector3 zenith, float clouds, Vector3 cloudColor, float haze,
                           float dust, int stars, List<Body> bodies) {}

    /**
     * @param degrees   apparent size
     * @param elevation degrees above the horizon, not used for the sun, which stands where the light comes from
     */
    public record Body(BodyKind kind, float degrees, float elevation) {}

    /**
     * Pictures of planets and moons that come with the game. Four of them share a texture with the stars, and a map
     * can only use one such texture.
     */
    public enum BodyKind {
        PALE_MOON, GREY_MOON, BLUE_PLANET, ORANGE_PLANET, SUN
    }
}
