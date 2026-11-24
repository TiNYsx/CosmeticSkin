package dev.tinysx.cosmeticskin.model;

import java.nio.file.Path;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.EquipmentSlot;

public record CosmeticDefinition(
   String id,
   String namespace,
   String modelPath,
   Material material,
   int customModelData,
   String displayName,
   Path namespaceRoot,
   Path modelFile,
   EquipmentSlot equipmentSlot,
   CosmeticType type,
   AttachmentTransform attachment,
   String permission,
   List<SkinDefinition> skins
) {
   public CosmeticDefinition(
      String id,
      String namespace,
      String modelPath,
      Material material,
      int customModelData,
      String displayName,
      Path namespaceRoot,
      Path modelFile,
      EquipmentSlot equipmentSlot,
      CosmeticType type,
      AttachmentTransform attachment,
      String permission,
      List<SkinDefinition> skins
   ) {
      permission = permission == null ? "" : permission;
      skins = List.copyOf(skins);
      this.id = id;
      this.namespace = namespace;
      this.modelPath = modelPath;
      this.material = material;
      this.customModelData = customModelData;
      this.displayName = displayName;
      this.namespaceRoot = namespaceRoot;
      this.modelFile = modelFile;
      this.equipmentSlot = equipmentSlot;
      this.type = type;
      this.attachment = attachment;
      this.permission = permission;
      this.skins = skins;
   }

   public CosmeticDefinition(
      String id,
      String namespace,
      String modelPath,
      Material material,
      int customModelData,
      String displayName,
      Path namespaceRoot,
      Path modelFile,
      EquipmentSlot equipmentSlot,
      List<SkinDefinition> skins
   ) {
      this(
         id,
         namespace,
         modelPath,
         material,
         customModelData,
         displayName,
         namespaceRoot,
         modelFile,
         equipmentSlot,
         CosmeticType.infer(equipmentSlot),
         AttachmentTransform.defaults(CosmeticType.infer(equipmentSlot)),
         "",
         skins
      );
   }

   public CosmeticDefinition(
      String id,
      String namespace,
      String modelPath,
      Material material,
      int customModelData,
      String displayName,
      Path namespaceRoot,
      Path modelFile,
      EquipmentSlot equipmentSlot,
      CosmeticType type,
      AttachmentTransform attachment,
      List<SkinDefinition> skins
   ) {
      this(id, namespace, modelPath, material, customModelData, displayName, namespaceRoot, modelFile, equipmentSlot, type, attachment, "", skins);
   }

   public SkinDefinition skin(String skinId) {
      return this.skins.stream().filter(skin -> skin.id().equals(skinId)).findFirst().orElse(null);
   }

   public CosmeticSlot cosmeticSlot() {
      return CosmeticSlot.forType(this.type);
   }
}
