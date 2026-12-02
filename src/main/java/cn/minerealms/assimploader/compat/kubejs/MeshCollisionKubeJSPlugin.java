package cn.minerealms.assimploader.compat.kubejs;

//? if forge {
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;

public final class MeshCollisionKubeJSPlugin extends KubeJSPlugin {
    @Override public void registerBindings(BindingsEvent event) {
        if (event.getType() == ScriptType.SERVER) {
            event.add("AssimpCollision", new MeshCollisionScriptApi());
        }
    }
}
//?}
//? if neoforge {
/*
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;

public final class MeshCollisionKubeJSPlugin implements KubeJSPlugin {
    @Override public void registerBindings(BindingRegistry registry) {
        if (registry.type() == ScriptType.SERVER) {
            registry.add("AssimpCollision", new MeshCollisionScriptApi());
        }
    }
}
*///?}
