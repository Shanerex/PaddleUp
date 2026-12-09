tags: [websocket, privacy, broadcast]
A STOMP broadcast goes to every member with no viewer, so a role-dependent field must be redacted there for the least-privileged reader.
Privileged roles (the Commissioner) then get the detail from a REST refetch, not the live payload; plan that refetch, or the live feed loses text.
Check privacy on all three paths separately: broadcast, replay (/events) and audit.
