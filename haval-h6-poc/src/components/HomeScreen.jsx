import { motion } from 'framer-motion'
import {
  IconNav, IconMedia, IconPhone, IconGauge, IconSettings, IconOffroad,
  IconChip, IconMic, IconClimate, IconSound, IconNetwork, IconShield,
} from './icons'
import { useCar, MAX_RPM } from '../car'

const TILES = [
  { id: 'obd', label: 'Telemetry', sub: 'CarPropertyManager', Icon: IconGauge, screen: 'obd', accent: true },
  { id: 'engineer', label: 'Engineering', sub: 'config · DTC · build', Icon: IconChip, screen: 'engineer', accent: true },
  { id: 'climate', label: 'Climate', sub: 'dual-zone · seats', Icon: IconClimate, screen: 'climate', accent: true },
  { id: 'platform', label: 'Platform', sub: 'mods · capabilities', Icon: IconShield, screen: 'platform', accent: true },
  { id: 'offroad', label: 'Terrain', sub: 'AWD torque split', Icon: IconOffroad, screen: 'offroad' },
  { id: 'sound', label: 'Sound', sub: 'DSP · EQ · field', Icon: IconSound, screen: 'sound' },
  { id: 'network', label: 'Network', sub: 'SOME/IP bus', Icon: IconNetwork, screen: 'network' },
  { id: 'voice', label: 'Voice', sub: 'custom wake word', Icon: IconMic, screen: 'voice' },
  { id: 'nav', label: 'Navigation', sub: 'cluster-ready', Icon: IconNav, screen: 'nav' },
  { id: 'media', label: 'Media', sub: 'HW decode', Icon: IconMedia, screen: 'media' },
  { id: 'phone', label: 'Phone', sub: 'BT hands-free', Icon: IconPhone, screen: 'phone' },
  { id: 'settings', label: 'Settings', sub: 'system', Icon: IconSettings, screen: 'settings' },
]

// 270° sweep speed arc
function HeroCluster() {
  const { s } = useCar()
  const R = 150
  const CIRC = 2 * Math.PI * R
  const sweep = 0.75 // 270deg
  const speedPct = Math.min(1, s.speed / 220)
  const rpmPct = Math.min(1, s.rpm / MAX_RPM)
  const gearLabel = s.gear === 'D' ? `D${s.currentGear}` : s.gear

  return (
    <div className="hero">
      <div className="hero-ring">
        <svg viewBox="0 0 360 360" className="hero-svg">
          <defs>
            <linearGradient id="garnet" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0" stopColor="#ff7d94" />
              <stop offset="1" stopColor="#7a1026" />
            </linearGradient>
          </defs>
          {/* track */}
          <circle cx="180" cy="180" r={R} className="hero-track"
            strokeDasharray={`${CIRC * sweep} ${CIRC}`}
            transform="rotate(135 180 180)" />
          {/* speed */}
          <circle cx="180" cy="180" r={R} className="hero-prog"
            strokeDasharray={`${CIRC * sweep * speedPct} ${CIRC}`}
            transform="rotate(135 180 180)" />
          {/* rpm inner */}
          <circle cx="180" cy="180" r={R - 26} className="hero-rpm-track"
            strokeDasharray={`${(2 * Math.PI * (R - 26)) * sweep} ${2 * Math.PI * (R - 26)}`}
            transform="rotate(135 180 180)" />
          <circle cx="180" cy="180" r={R - 26} className={`hero-rpm ${rpmPct > 0.85 ? 'redline' : ''}`}
            strokeDasharray={`${(2 * Math.PI * (R - 26)) * sweep * rpmPct} ${2 * Math.PI * (R - 26)}`}
            transform="rotate(135 180 180)" />
        </svg>
        <div className="hero-read">
          <div className="hero-speed">{Math.round(s.speed)}</div>
          <div className="hero-unit">km/h</div>
          <div className="hero-sub">
            <span className={`hero-gear ${s.gear === 'D' ? 'd' : ''}`}>{gearLabel}</span>
            <span className="hero-rpmv">{Math.round(s.rpm)} rpm</span>
          </div>
        </div>
      </div>
      <div className="hero-meta">
        <div className={`hero-mode ${s.ignition ? 'on' : ''}`}>{s.driveMode}</div>
        <div className="hero-stats">
          <div><b>{s.boost.toFixed(1)}</b><span>bar</span></div>
          <div><b>{Math.round(s.coolant)}°</b><span>coolant</span></div>
          <div><b>{Math.round(s.fuel)}%</b><span>fuel</span></div>
          <div className={s.awdEngaged ? 'awd' : ''}><b>{s.awdEngaged ? 'AWD' : '2WD'}</b><span>drive</span></div>
        </div>
      </div>
    </div>
  )
}

const MOD_CHIPS = [
  { k: 'root', label: 'ADB ROOT', ok: true },
  { k: 'wl', label: 'WHITELIST BYPASS', ok: true },
  { k: 'sign', label: 'TIER-0 SIGNING', ok: true },
  { k: 'wadb', label: 'WIRELESS ADB', ok: true },
  { k: 'verity', label: 'VERITY LOCKED', ok: false },
]

export default function HomeScreen({ onOpen }) {
  const container = { hidden: {}, show: { transition: { staggerChildren: 0.04 } } }
  const item = {
    hidden: { opacity: 0, y: 16, scale: 0.97 },
    show: { opacity: 1, y: 0, scale: 1, transition: { type: 'spring', stiffness: 280, damping: 24 } },
  }

  return (
    <div className="hub">
      <div className="hub-main">
        <motion.div initial={{ opacity: 0, x: -20 }} animate={{ opacity: 1, x: 0 }} transition={{ type: 'spring', stiffness: 200, damping: 26 }}>
          <HeroCluster />
        </motion.div>

        <motion.div className="bento" variants={container} initial="hidden" animate="show">
          {TILES.map((t) => (
            <motion.button
              key={t.id}
              className={`btile ${t.accent ? 'accent' : ''} ${t.span === 2 ? 'wide' : ''}`}
              variants={item}
              whileHover={{ scale: 1.03, y: -2 }}
              whileTap={{ scale: 0.97 }}
              onClick={() => onOpen(t.screen)}
            >
              <t.Icon width="30" height="30" />
              <div className="btile-text">
                <span className="btile-label">{t.label}</span>
                <span className="btile-sub">{t.sub}</span>
              </div>
            </motion.button>
          ))}
        </motion.div>
      </div>

      <div className="modbar">
        <span className="modbar-id">GWMV3 · B01G · Android 9 · r8a7795</span>
        <div className="modbar-chips">
          {MOD_CHIPS.map((c) => (
            <button key={c.k} className={`mchip ${c.ok ? 'ok' : 'no'}`} onClick={() => onOpen('engineer')}>
              <span className="mdot" />{c.label}
            </button>
          ))}
        </div>
      </div>
    </div>
  )
}
