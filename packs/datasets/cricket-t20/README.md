# Cricket T20 season datasets

Season player pools for the `cricket-t20` pack. Import one as App Admin (Admin > Season data import);
each import becomes the next immutable dataset version. These files are not read at startup: the pack
loader only reads `*.json` directly in `packs/`.

## ipl-2027.csv

384 players. 248 of them are the squad members of the 10 IPL 2027 franchises after the auction in
Goa on 16 December 2026: 181 retained players and 67 bought at the auction. The other 136 are key
players who went unsold at that auction. They play only if a franchise signs them as a replacement.

- **Bought players (67):** base price, role, country and capped status come from the official
  282-player shortlist ([CricTracker list](https://www.crictracker.com/cricket-news/ipl-2027-auction-full-list-of-shortlisted-players-and-their-base-prices/)).
  The sold list was cross-checked against Wikipedia and iplauction.com.in.
- **Retained players (181):** the list comes from
  [Wikipedia: 2027 IPL personnel changes](https://en.wikipedia.org/wiki/List_of_2027_Indian_Premier_League_personnel_changes).
  Retained players have no real base price, so one was assigned by tier: 200 (Rs 2 Cr) for stars,
  150 or 100 for established internationals, 75 for fringe internationals, and 50 or 30 for uncapped
  players. Role and capped status were assigned by hand and are worth a check by the Commissioner.
- **Unsold players (136):** taken from the same official shortlist, with their real base prices. They
  are all 52 unsold capped players, the 8 unsold uncapped overseas players, and 76 uncapped Indians
  with IPL or strong domestic records. The selection is a judgment call. Two Rs 1.25 Cr players
  (Matthew Forde, Billy Stanlake) are listed at 120, because 125 is off the preset increment ladder.
- **Sets:** Marquee (20 headline players), then Capped and Uncapped sets for each role, then
  "Unsold capped <role>" and "Unsold uncapped <role>" sets, so the room can see who is not in any squad.
- **Career stats:** T20I and T20 figures (matches, runs, batting average, high score, wickets,
  bowling average, best) were taken from each capped player's Wikipedia infobox on 2026-12-17. 171 of
  183 capped players have them. Strike rate and economy are blank because infoboxes don't carry them.
  There are no IPL-career figures, because the sites that publish them block automated fetches.
  Uncapped players have no stats.
- **Left out:** Nahid Rana (BAN). One fan site lists him as sold to RR, but he is not on the official
  shortlist, so his sale is unconfirmed.
- **Prices are in lakh** (the pack's minor unit). Every price is on the preset increment ladder.
  Rs 1.25 Cr (125) is off the ladder, so those two players were listed at 120.
- **Check:** Matthew Fisher is listed as New Zealand, as the shortlist gives it, but he may be the
  England bowler. He carries the overseas tag either way.
