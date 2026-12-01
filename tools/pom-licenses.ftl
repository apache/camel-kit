<#list dependencyMap as entry>
<#assign project = entry.getKey()>
<#list project.licenses as license>
${project.groupId}:${project.artifactId}:${project.version}	${(license.name!"")?trim?replace(r"\s+", " ", "r")}	${(license.url!"")?trim?replace(r"\s+", " ", "r")}
</#list>
</#list>
