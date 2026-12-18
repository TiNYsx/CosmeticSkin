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

   /** Entry whose tint is the item's dyed colour (default white) instead of shader numbers. */
   public static final int DYE_TINT = -2;

   private static JsonObject tintOf(int value) {
      JsonObject tint = new JsonObject();
      if (value == DYE_TINT) {
         tint.addProperty("type", "minecraft:dye");
         tint.addProperty("default", 16777215);
      } else {
         tint.addProperty("type", "minecraft:constant");
         tint.addProperty("value", value);
      }
      return tint;
   }

   /** @param selectorColor RGB int the shader reads from the vertex colour ({@code (selector+1, 1, 254)}), or {@link #NO_TINT}. */
   public record Entry(int cmd, String model, int selectorColor) {
   }

   /** Texture number only (no effect). */
   public static int selectorColor(int selector) {
      return selectorColor(selector, 0);
   }

   /** Packs a texture number (0-254) and an effect number (0-254, 0 = none) into the tint colour {@code (texture+1, effect+1, 254)} the shaders read. */
   public static int selectorColor(int texture, int effect) {
      if (texture < 0 || texture > 254 || effect < 0 || effect > 253) {
         throw new IllegalArgumentException("shader numbers out of range: texture " + texture + ", effect " + effect);
      }
      return ((texture + 1) << 16) | ((effect + 1) << 8) | 254;
   }

   /** Standalone definition ({@code assets/<ns>/items/<id>.json}) for one model, with the shader selector tint when present. */
   public static String buildSingle(String model, int selectorColor) {
      JsonObject node = new JsonObject();
      node.addProperty("type", "minecraft:model");
      node.addProperty("model", model);
      if (selectorColor != NO_TINT) {
         JsonArray tints = new JsonArray();
         tints.add(tintOf(selectorColor));
         node.add("tints", tints);
      }
      JsonObject root = new JsonObject();
      root.add("model", node);
      return GSON.toJson(root) + "\n";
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
            JsonArray tints = new JsonArray();
            tints.add(tintOf(entry.selectorColor()));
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

   /**
    * Drops range_dispatch entries that point into one of our own resource namespaces. For Nexo the scanned pack.zip is Nexo's merged
    * output, which already holds the definition we exported last time (with models that no longer exist after Nexo re-obfuscates),
    * so without this every rebuild re-imports stale entries and takes their numbers.
    */
   public static JsonObject withoutNamespaces(JsonObject existing, Set<String> namespaces) {
      if (existing == null || namespaces.isEmpty() || !existing.has("model") || !existing.get("model").isJsonObject()) {
         return existing;
      }
      JsonObject root = existing.deepCopy();
      JsonObject model = root.getAsJsonObject("model");
      if (!isCustomModelDataDispatch(model) || !model.has("entries") || !model.get("entries").isJsonArray()) {
         return root;
      }
      JsonArray kept = new JsonArray();
      for (JsonElement element : model.getAsJsonArray("entries")) {
         if (!referencesNamespace(element, namespaces)) {
            kept.add(element);
         }
      }
      model.add("entries", kept);
      return root;
   }

   private static boolean referencesNamespace(JsonElement element, Set<String> namespaces) {
      if (element.isJsonObject()) {
         for (var member : element.getAsJsonObject().entrySet()) {
            if (member.getKey().equals("model") && member.getValue().isJsonPrimitive()) {
               String id = member.getValue().getAsString();
               int colon = id.indexOf(':');
               if (colon > 0 && namespaces.contains(id.substring(0, colon).toLowerCase(Locale.ROOT))) {
                  return true;
               }
            } else if (referencesNamespace(member.getValue(), namespaces)) {
               return true;
            }
         }
      } else if (element.isJsonArray()) {
         for (JsonElement child : element.getAsJsonArray()) {
            if (referencesNamespace(child, namespaces)) {
               return true;
            }
         }
      }
      return false;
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
