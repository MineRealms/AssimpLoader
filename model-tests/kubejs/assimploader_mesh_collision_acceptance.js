AssimpCollision.register('smoke:kubejs_knife',
    'assimpshowcase:assimp_collision_models/showcase/knife_material.fbx',
    JSON.stringify({meshIncludes: ['*'], meshExcludes: ['*helper*'], resolution: 0.125}));
console.info('[MeshCollisionSmoke] Registered server collision profile through AssimpCollision');
