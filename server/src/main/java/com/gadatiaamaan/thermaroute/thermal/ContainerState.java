package com.gadatiaamaan.thermaroute.thermal;

/**
 * What a container is like inside at one moment.
 *
 * @param temperature the temperature around the medicine, in °C
 * @param melted      share of the cold packs that has melted, from 0 to 1 (passive boxes only)
 * @param battery     share of the battery left, from 0 to 1 (active containers only)
 */
public record ContainerState(double temperature, double melted, double battery) {
}
