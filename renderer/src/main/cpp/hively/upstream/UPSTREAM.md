HivelyTracker replay, BSD-3-Clause, upstream commit
f393ca7c6416f00bcb574b334a7e8b57dcb19eb2
(https://github.com/pete-gordon/hivelytracker), Replayer_Windows.
Source only; no songs or assets bundled. Local changes: explicit signed samples,
extern table declarations, defined arithmetic for filter generation and noise,
zero-initialized state, bounded position/filter/square accesses and zero-delta guard.
The caller must run hively::validate before passing data to hvl_ParseTune.
