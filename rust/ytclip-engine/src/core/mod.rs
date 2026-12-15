//! The logic of YtClip that is not a screen: the queue, the download flow, the requests to yt-dlp,
//! the video details, the presets, the history, the backup and the statistics.
//!
//! Everything here is plain data and rules, with no file, no process and no Android class in
//! sight: the Kotlin side asks for a decision (`dispatch`), carries out what comes back (an
//! effect) and tells the result. That keeps the rules in one language and lets them be tested on
//! the development machine.

pub mod jsonx;
