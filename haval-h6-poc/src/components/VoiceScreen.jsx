import { useState } from 'react'
import { motion } from 'framer-motion'
import { IconMic } from './icons'

const BROADCASTS = [
  ['Low fuel', 'def_vr_broadcast_navi_low_fuel_enable', true],
  ['Low battery', 'def_vr_broadcast_navi_low_battery_enable', false],
  ['Bad weather', 'def_vr_broadcast_weather_bad_enable', true],
  ['Good weather', 'def_vr_broadcast_weather_good_enable', false],
  ['Commute reminder', 'def_vr_broadcast_navi_commute_enable', true],
  ['Avoid congestion', 'def_vr_broadcast_navi_avoid_congestion_enable', true],
  ['Destination parking', 'def_vr_broadcast_navi_destination_parking_enable', true],
  ['Maintenance due', 'def_vr_broadcast_maintain_enable', false],
  ['HVAC changes', 'def_vr_broadcast_hvac_enable', false],
]

export default function VoiceScreen() {
  const [wake, setWake] = useState('Hello Haval')
  const [owner, setOwner] = useState('Myburgh')
  const [ownerOn, setOwnerOn] = useState(true)
  const [oneShot, setOneShot] = useState(true)
  const [awake, setAwake] = useState(20)
  const [casts, setCasts] = useState(() => BROADCASTS.map((b) => b[2]))
  const [listening, setListening] = useState(false)

  return (
    <div className="voice">
      <div className="voice-left">
        <button className={`voice-orb ${listening ? 'on' : ''}`} onClick={() => setListening((v) => !v)}>
          <span className="voice-orb-ring" />
          <span className="voice-orb-ring d2" />
          <IconMic width="54" height="54" />
        </button>
        <div className="voice-wake-say">“{wake}”</div>
        <div className="voice-hint">{listening ? 'Listening…' : ownerOn ? `Welcome back, ${owner}.` : 'Tap the orb or say the wake word'}</div>

        <div className="voice-field">
          <label>Custom wake word <code>def_vr_custom_wake_up_word</code></label>
          <input value={wake} onChange={(e) => setWake(e.target.value)} maxLength={20} />
        </div>
        <div className="voice-field">
          <label>Owner name <code>def_vr_owner_name_customize</code></label>
          <div className="voice-field-row">
            <input value={owner} onChange={(e) => setOwner(e.target.value)} maxLength={16} disabled={!ownerOn} />
            <button className={`vtoggle ${ownerOn ? 'on' : ''}`} onClick={() => setOwnerOn((v) => !v)}>{ownerOn ? 'ON' : 'OFF'}</button>
          </div>
        </div>
      </div>

      <div className="voice-right">
        <div className="voice-opts">
          <div className="vopt">
            <div><b>One-shot command</b><span>def_vr_one_shot_enable</span></div>
            <button className={`vtoggle ${oneShot ? 'on' : ''}`} onClick={() => setOneShot((v) => !v)}>{oneShot ? 'ON' : 'OFF'}</button>
          </div>
          <div className="vopt">
            <div><b>Mic keep-awake</b><span>def_vr_keep_awake_duration · {awake}s</span></div>
            <input type="range" min="5" max="60" step="5" value={awake} onChange={(e) => setAwake(+e.target.value)} />
          </div>
        </div>

        <div className="voice-casts-head">Announcements <code>def_vr_broadcast_*</code></div>
        <div className="voice-casts">
          {BROADCASTS.map(([label, key], i) => (
            <motion.button
              key={key}
              className={`vcast ${casts[i] ? 'on' : ''}`}
              whileTap={{ scale: 0.96 }}
              onClick={() => setCasts((s) => s.map((x, j) => (j === i ? !x : x)))}
            >
              <span className="vcast-dot" />
              <span className="vcast-label">{label}</span>
            </motion.button>
          ))}
        </div>
      </div>
    </div>
  )
}
