package cn.minerealms.assimpshowcase.showcase;

import net.minecraft.resources.ResourceLocation;
import cn.minerealms.assimploader.util.ResourceLocations;

public enum ShowcaseModel {
    CIWS_MATERIAL("ciws_material", "CIWS", "Material colors"),
    CIWS_TEXTURED("ciws_textured", "CIWS", "Embedded texture"),
    KNIFE_MATERIAL("knife_material", "Knife", "Material colors"),
    KNIFE_TEXTURED("knife_textured", "Knife", "Embedded texture"),
    PROBE_NO_UV("probe_no_uv", "Axis probe", "No UV / no texture"),
    PROBE_TEXTURED("probe_textured", "Axis probe", "Embedded texture"),
    PBR_PROBE("pbr_probe", "PBR materials", "Matte / polished / metal"),
    PORTAL_PBR("portal_pbr", "Sci-fi portal", "Metal / glass / normal maps"),
    ROCKET_ENGINE("rocket_engine", "Rocket engine", "PBR / volumetric exhaust"),
    PHYSICS_WOOD_COLUMN("physics_wood_column", "Wood column", "Mesh perforation / support fracture"),
    PHYSICS_CONCRETE_COLUMN("physics_concrete_column", "Concrete column", "Exit spall / fracture"),
    PHYSICS_STEEL_PLATE("physics_steel_plate", "Steel plate", "Angle / penetration / ricochet"),
    PHYSICS_CAN("physics_can", "Thin-wall can", "Closed hollow solid / aluminum"),
    PHYSICS_WINDOW("physics_window", "Glass and steel window", "Independent material regions"),
    HIGHBONE_PROBE("highbone_probe", "256-bone probe", "Skinned animation / Morph");

    private final String modelName;
    private final String title;
    private final String subtitle;

    ShowcaseModel(String modelName, String title, String subtitle) {
        this.modelName = modelName;
        this.title = title;
        this.subtitle = subtitle;
    }

    public String modelName() { return modelName; }
    public String registryName() { return "showcase_" + modelName; }
    public String title() { return title; }
    public String subtitle() { return subtitle; }
    public boolean isGalleryExhibit() { return this != ROCKET_ENGINE && this != HIGHBONE_PROBE; }
    public ResourceLocation meshCollisionProfile() {
        return ResourceLocations.of("assimpshowcase", "showcase/" + modelName);
    }
}
