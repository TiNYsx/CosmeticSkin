package dev.tinysx.cosmeticskin.addon;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Builds {@code assets/minecraft/items/<material>.json}: a range_dispatch on custom_model_data that maps each
 * provider-issued number to our model, with the shader's skin selector baked in as a constant tint.
 */
public final class ItemDefinitionWriter {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

   private ItemDefinitionWriter() {
   }

   /** Entry without a shader tint (versions that have no item shader). */
   public static final int NO_TINT = -1;

   /** @param selectorColor RGB int the shader reads from the vertex colour ({@code (selector+1, 1, 254)}), or {@link #NO_TINT}. */
   public record Entry(int cmd, String model, int selectorColor) {
   }

   /** Packs a shader selector index (0-254) into the tint colour the vertex shader expects. */
   public static int selectorColor(int selector) {
      if (selector < 0 || selector > 254) {
         throw new IllegalArgumentException("selector out of range: " + selector);
      }
      return ((selector + 1) << 16) | (1 << 8) | 254;
   }

   public static String build(String material, List<Entry> entries, JsonObject existing) {
      JsonArray merged = new JsonArray();
      JsonObject fallback = null;
      List<JsonObject> kept = new ArrayList<>();
      Set<Integer> ours = new TreeSet<>();
      entries.forEach(e -> ours.add(e.cmd()));

      if (existing != null && existing.has("model") && existing.get("model").isJsonObject()) {
         JsonObject model = existing.getAsJsonObject("model");
         if (isCustomModelDataDispatch(model)) {
            if (model.has("fallback") && model.get("fallback").isJsonObject()) {
               fallback = model.getAsJsonObject("fallback");
            }
            if (model.has("entries") && model.get("entries").isJsonArray()) {
               for (JsonElement element : model.getAsJsonArray("entries")) {
                  if (element.isJsonObject() && element.getAsJsonObject().has("threshold")
                     && !ours.contains((int)element.getAsJsonObject().get("threshold").getAsDouble())) {
                     kept.add(element.getAsJsonObject());
                  }
               }
            }
         } else {
            fallback = model; // someone else's plain model becomes the fallback instead of being lost
         }
      }
      if (fallback == null) {
         fallback = new JsonObject();
         fallback.addProperty("type", "minecraft:model");
         fallback.addProperty("model", "minecraft:item/" + material.toLowerCase(Locale.ROOT));
      }

      for (Entry entry : entries) {
         JsonObject model = new JsonObject();
         model.addProperty("type", "minecraft:model");
         model.addProperty("model", entry.model());
         if (entry.selectorColor() != NO_TINT) {
            JsonObject tint = new JsonObject();
            tint.addProperty("type", "minecraft:constant");
            tint.addProperty("value", entry.selectorColor());
            JsonArray tints = new JsonArray();
            tints.add(tint);
            model.add("tints", tints);
         }
         JsonObject item = new JsonObject();
         item.addProperty("threshold", entry.cmd());
         item.add("model", model);
         kept.add(item);
      }
      kept.sort(Comparator.comparingDouble(o -> o.get("threshold").getAsDouble()));
      kept.forEach(merged::add);

      JsonObject dispatch = new JsonObject();
      dispatch.addProperty("type", "minecraft:range_dispatch");
      dispatch.addProperty("property", "minecraft:custom_model_data");
      dispatch.addProperty("index", 0);
      dispatch.add("fallback", fallback);
      dispatch.add("entries", merged);
      JsonObject root = new JsonObject();
      root.add("model", dispatch);
      return GSON.toJson(root) + "\n";
   }

   /**
    * Pre-1.21.4 equivalent: {@code assets/minecraft/models/item/<material>.json} with custom_model_data overrides.
    * Existing overrides of the same file are kept; ours replace the same numbers.
    */
   public static String buildLegacy(String material, List<Entry> entries, JsonObject existing) {
      String name = material.toLowerCase(Locale.ROOT);
      JsonObject root = existing != null ? existing.deepCopy() : new JsonObject();
      if (!root.has("parent")) {
         root.addProperty("parent", "minecraft:item/generated");
      }
      if (!root.has("textures")) {
         JsonObject textures = new JsonObject();
         textures.addProperty("layer0", "minecraft:item/" + name);
         root.add("textures", textures);
      }
      Set<Integer> ours = new TreeSet<>();
      entries.forEach(e -> ours.add(e.cmd()));
      List<JsonObject> overrides = new ArrayList<>();
      if (root.has("overrides") && root.get("overrides").isJsonArray()) {
         for (JsonElement element : root.getAsJsonArray("overrides")) {
            if (!element.isJsonObject()) {
               continue;
            }
            JsonObject predicate = element.getAsJsonObject().has("predicate") && element.getAsJsonObject().get("predicate").isJsonObject()
               ? element.getAsJsonObject().getAsJsonObject("predicate") : null;
            boolean replaced = predicate != null && predicate.has("custom_model_data") && ours.contains((int)predicate.get("custom_model_data").getAsDouble());
            if (!replaced) {
               overrides.add(element.getAsJsonObject());
            }
         }
      }
      for (Entry entry : entries) {
         JsonObject predicate = new JsonObject();
         predicate.addProperty("custom_model_data", entry.cmd());
         JsonObject override = new JsonObject();
         override.add("predicate", predicate);
         override.addProperty("model", entry.model());
         overrides.add(override);
      }
      overrides.sort(Comparator.comparingDouble(o -> o.has("predicate") && o.getAsJsonObject("predicate").has("custom_model_data")
         ? o.getAsJsonObject("predicate").get("custom_model_data").getAsDouble() : -1.0));
      JsonArray array = new JsonArray();
      overrides.forEach(array::add);
      root.add("overrides", array);
      return GSON.toJson(root) + "\n";
   }

   /** Custom-model-data thresholds an existing definition already uses. */
   public static Set<Integer> thresholds(JsonObject existing) {
      Set<Integer> result = new TreeSet<>();
      if (existing != null && existing.has("model") && existing.get("model").isJsonObject() && isCustomModelDataDispatch(existing.getAsJsonObject("model"))) {
         JsonObject model = existing.getAsJsonObject("model");
         if (model.has("entries") && model.get("entries").isJsonArray()) {
            for (JsonElement element : model.getAsJsonArray("entries")) {
               if (element.isJsonObject() && element.getAsJsonObject().has("threshold")) {
                  result.add((int)element.getAsJsonObject().get("threshold").getAsDouble());
               }
            }
         }
      }
      return result;
   }

   private static boolean isCustomModelDataDispatch(JsonObject model) {
      String type = model.has("type") ? model.get("type").getAsString().replace("minecraft:", "") : "";
      String property = model.has("property") ? model.get("property").getAsString().replace("minecraft:", "") : "";
      int index = model.has("index") ? model.get("index").getAsInt() : 0;
      return type.equals("range_dispatch") && property.equals("custom_model_data") && index == 0;
   }
}
