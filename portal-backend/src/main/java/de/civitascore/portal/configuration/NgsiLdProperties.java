package de.civitascore.portal.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Switches the NGSI-LD feature on or off, bound from the {@code civitas.ngsild.*} namespace (env
 * {@code CIVITAS_NGSILD_ENABLED}). Off by default: an installation without an NGSI-LD broker must
 * not offer NGSI-LD Data storages or NGSI-LD named APIs. Existing NGSI-LD resources stay readable
 * when the feature is off.
 *
 * @param enabled whether new NGSI-LD Data storages and named APIs can be created
 */
@ConfigurationProperties(prefix = "civitas.ngsild")
public record NgsiLdProperties(@DefaultValue("false") boolean enabled) {}
