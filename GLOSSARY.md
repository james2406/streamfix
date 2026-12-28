# StreamFix

StreamFix helps TiviMate play H.264 video on affected Fire TV devices.

## Language

**Unaligned retry**

A new request that resumes partway through a transport packet. StreamFix preserves the leading fragment. Repair can resume at the next complete packet once the response contains enough bytes to identify packet boundaries.

**Misplaced AUD**

An H.264 access unit delimiter (AUD) that comes after the parameter sets for the picture it introduces. This order can cause the player to group those parameter sets with the previous picture.

**Keyframe repair**

The correction of a misplaced AUD for one keyframe. A repair count records these corrections and gives no information about whether playback recovered.
