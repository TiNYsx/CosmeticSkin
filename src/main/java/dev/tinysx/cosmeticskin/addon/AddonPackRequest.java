package dev.tinysx.cosmeticskin.addon;

import com.google.gson.JsonObject;
import java.util.List;

/**
 * Extra pack content for addon mode.
 *
 * @param material           vanilla material whose item definition we generate
 * @param entries            provider items to expose
 * @param existingDefinition another plugin's definition of the same material to merge with, or null
 */
public record AddonPackRequest(String material, List<AddonEntry> entries, JsonObject existingDefinition) {
}
