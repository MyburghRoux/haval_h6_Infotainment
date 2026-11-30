import { useState } from 'react'
import { motion } from 'framer-motion'

// Capability cards distilled from HACKS.md (tiers A–G)
const CARDS = [
  {
    id: 'cast', title: 'Screen mirroring', tag: 'A',
    desc: 'com.softmedia.receiver already listening — Cast, AirPlay, DLNA + WiFi Display.',
    meta: 'Cast 8008/8009 · AirPlay 7001/7100 · DLNA 3500/3600',
    on: true,
  },
  {
    id: 'cluster', title: 'Cluster / rear display push', tag: 'A',
    desc: 'Two live HDMI layer stacks. Push any app to the instrument cluster or rear screen.',
    meta: 'am start --display 1 · CAR_DISPLAY_IN_CLUSTER',
    on: false,
  },
  {
    id: 'rro', title: 'Verity-free theming (RRO)', tag: 'A',
    desc: 'Runtime Resource Overlays re-skin SystemUI without disabling dm-verity.',
    meta: 'cmd overlay enable · MODIFY_THEME_OVERLAY',
    on: false,
  },
  {
    id: 'termux', title: 'Car-Linux server', tag: 'D',
    desc: 'Root + Termux. SSH in, ad-block DNS on the hotspot, NAS on 33 GB of empty partitions.',
    meta: 'sshd · dnsmasq · /autonavi 20G + /tencent 13G',
    on: false,
  },
  {
    id: 'debloat', title: 'Telemetry block', tag: 'E',
    desc: 'Revoke net/location from Beantechs + Tencent + cloudlog via appops — OTA-safe.',
    meta: 'cmd appops · com.beantechs.datatrackservice',
    on: false,
  },
  {
    id: 'install', title: 'Whitelist bypass', tag: 'B',
    desc: 'Framework install whitelist bypassed by root. Any APK installs via pm install.',
    meta: 'pm install (rish) · 4-installer whitelist',
    on: true,
  },
]

export default function PlatformScreen() {
  const [cards, setCards] = useState(() => Object.fromEntries(CARDS.map((c) => [c.id, c.on])))

  return (
    <div className="plat">
      <div className="plat-head">
        <div>
          <div className="plat-title"><span className="eng-badge">PLATFORM</span> Mods &amp; capabilities</div>
          <div className="eng-note">AOSP platform test-key confirmed → signature-level APIs buildable · adb root · SELinux enforcing · verity locked</div>
        </div>
        <div className="plat-stat">
          <div className="pstat"><b>82</b><span>packages</span></div>
          <div className="pstat"><b>55</b><span>priv-app</span></div>
          <div className="pstat"><b>3</b><span>displays</span></div>
        </div>
      </div>

      <div className="plat-grid">
        {CARDS.map((c, i) => (
          <motion.div key={c.id} className={`pcard ${cards[c.id] ? 'on' : ''}`}
            initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: i * 0.04 }}>
            <div className="pcard-top">
              <span className="pcard-tag">§{c.tag}</span>
              <button className={`vtoggle ${cards[c.id] ? 'on' : ''}`} onClick={() => setCards((s) => ({ ...s, [c.id]: !s[c.id] }))}>
                {cards[c.id] ? 'ACTIVE' : 'ENABLE'}
              </button>
            </div>
            <div className="pcard-title">{c.title}</div>
            <div className="pcard-desc">{c.desc}</div>
            <div className="pcard-meta">{c.meta}</div>
          </motion.div>
        ))}
      </div>
    </div>
  )
}
