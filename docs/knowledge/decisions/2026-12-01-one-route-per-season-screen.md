tags: [web, routing, leaderboard]
Standings, matches, match, breakdown and player matches each get their own route, not one in-memory page.
Why: deep links, new tabs and the back button work, and the e2e can follow standings > squad > player > breakdown by URL.
Reads refetch on focus and visibility so a save in another tab shows without reload.
