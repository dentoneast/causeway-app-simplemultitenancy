ALTER TABLE causewayExtSecman.ApplicationPermission ADD CONSTRAINT ApplicationPermission_role_feature_rule__UNQ UNIQUE (roleId, featureSort, featureFqn, rule);
ALTER TABLE causewayExtSecman.ApplicationRole ADD CONSTRAINT ApplicationRole__name__UNQ UNIQUE (name);
ALTER TABLE causewayExtSecman.ApplicationTenancy ADD CONSTRAINT ApplicationTenancy__name__UNQ UNIQUE (name);
ALTER TABLE causewayExtSecman.ApplicationUser ADD CONSTRAINT ApplicationUser__username__UNQ UNIQUE (username);
ALTER TABLE simple.SIMPLEOBJECT ADD CONSTRAINT SimpleObject__name__UNQ UNIQUE (name);

ALTER TABLE causewayExtSecman.ApplicationPermission ADD CONSTRAINT FK_ApplicationPermission_roleId FOREIGN KEY (roleId) REFERENCES causewayExtSecman.ApplicationRole (ID);
ALTER TABLE causewayExtSecman.ApplicationTenancy ADD CONSTRAINT FK_ApplicationTenancy_parentPath FOREIGN KEY (parentPath) REFERENCES causewayExtSecman.ApplicationTenancy (PATH);
ALTER TABLE causewayExtSecman.ApplicationUserRoles ADD CONSTRAINT FK_ApplicationUserRoles_roleId FOREIGN KEY (roleId) REFERENCES causewayExtSecman.ApplicationRole (ID);
ALTER TABLE causewayExtSecman.ApplicationUserRoles ADD CONSTRAINT FK_ApplicationUserRoles_userId FOREIGN KEY (userId) REFERENCES causewayExtSecman.ApplicationUser (ID);
