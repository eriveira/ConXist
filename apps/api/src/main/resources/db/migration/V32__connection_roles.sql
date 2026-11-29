-- Owner, 2026-11-29 (ADR 0032): Settings › MCPs becomes Settings › Connections, and each connection plays one or more
-- roles: Source (ConXist reads from it, on Home), Storage (the workspace keeps files there) and Tool (agents may use its
-- ticked tools). A server added before has none stored (all three null): it plays what it did, a source when ConXist has
-- a view for it, and a tool. Once set, all three are set and at least one is true.

alter table mcp_servers
    add column plays_source  boolean,
    add column plays_storage boolean,
    add column plays_tool    boolean,
    add constraint mcp_servers_roles check (
        (plays_source is null and plays_storage is null and plays_tool is null)
        or (plays_source is not null and plays_storage is not null and plays_tool is not null
            and (plays_source or plays_storage or plays_tool)));
