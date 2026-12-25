package com.mantis.domain;

/** Role of a user inside one organization; never a global identity or project access level. */
public enum OrganizationRole {
    OWNER,
    ADMIN,
    MEMBER
}
