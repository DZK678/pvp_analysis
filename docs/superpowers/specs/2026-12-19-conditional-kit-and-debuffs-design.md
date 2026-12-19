# Conditional kit metrics, re-totem scenarios and debuff throws

**Why:** on an SMP kits differ. A player must not lose Skill for gear they did not have or a choice that kept them alive.

**Approach (approved):** judge a part of Mechanics only when the fight gave a reason to, and hand its weight to the rest otherwise.

- **Kit:** hotbar and offhand, polled every tick of a fight. The snapshot at the start alone would miss items taken later.
- **Defense:** parries count only on actual blocks. The shield tip needs a shield in some known fight of the window.
- **Shield play:** needs a blocking opponent and an axe, or an actual break.
- **Techniques:** always judged from 2 mace or spear hits (one may be a misclick), otherwise a bonus only. Rejected: switching the block on for any technique, because one cobweb would then lower the score.
- **Re-totem:** decided by the spare totem at the moment of the pop: timed (60 ticks), ignored, or failed (death within 100 ticks).
- **Debuffs:** part of Techniques (10 of its 30 points), not of heal efficiency. That one measures wasted resources and only scales Resource Efficiency, while placing a splash is aim and spacing. The cap keeps one missed potion from costing the whole block.

**Non-goals:** new rows in the dossier screen, a change of the wire format, recomputing stored fights.
