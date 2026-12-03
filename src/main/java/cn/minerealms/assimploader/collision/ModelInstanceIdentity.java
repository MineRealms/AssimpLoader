package cn.minerealms.assimploader.collision;

import java.util.UUID;

/** Persistent identity of a placed model. Owners save and synchronize it with their ordinary world data. */
public interface ModelInstanceIdentity {
    UUID modelInstanceId();
}
