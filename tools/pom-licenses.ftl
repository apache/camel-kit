<#function runtimeJar dep>
<#return dep.type == "jar" && !dep.isOptional() && ["", "compile", "runtime"]?seq_contains(dep.scope!"")>
</#function>
<#list dependencyMap as entry>
<#assign project = entry.getKey()>
<#list project.licenses as license>
${project.groupId}:${project.artifactId}:${project.version}	${(license.name!"")?trim?replace(r"\s+", " ", "r")}	${(license.url!"")?trim?replace(r"\s+", " ", "r")}
</#list>
<#assign activeProfiles = project.activeProfiles?map(p -> p.id)>
<#assign selectedDependencies = project.dependencies?filter(runtimeJar)?map(d -> d.managementKey)>
<#list project.model.profiles as profile>
<#if (profile.activation.os)?? && !activeProfiles?seq_contains(profile.id)>
<#list profile.dependencies?filter(runtimeJar) as dep>
<#if (dep.version)?has_content && !selectedDependencies?seq_contains(dep.managementKey)>
@inactive-os	${dep.groupId}:${dep.artifactId}<#if (dep.classifier)?has_content>:${dep.classifier}</#if>	${dep.version}
</#if>
</#list>
</#if>
</#list>
</#list>
