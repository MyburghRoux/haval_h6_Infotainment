import { useState } from 'react'

// From settings_list.txt android.car.* + AptivCarSetting (recon)
const DSP = [
  ['Clari-Fi restoration', 'android.car.CLARIFI_STATUS', true],
  ['DTS (internal amp)', 'android.car.DTS_FOR_INTERNAL_AMP_STATUS', true],
  ['IESS immersive', 'android.car.IESS_STATUS', true],
  ['Natural Sound', 'android.car.NATURAL_SOUND_STATUS', true],
  ['QuantumLogic (QLI)', 'android.car.QLI_STATUS', false],
]

const EQ_BANDS = ['Bass', 'Mid', 'Treble']

export default function SoundScreen() {
  const [dsp, setDsp] = useState(() => DSP.map((d) => d[2]))
  const [eq, setEq] = useState([5, 3, 6])
  const [balance, setBalance] = useState(0) // -9..9  L/R
  const [fade, setFade] = useState(0)       // -9..9  R(ear)/F(ront)
  const [speedComp, setSpeedComp] = useState(0) // 0..3
  const [chime, setChime] = useState(6)
  const [maxVol, setMaxVol] = useState(32)
  const [avrcp, setAvrcp] = useState(false)
  const [cap, setCap] = useState({ bt: false, media: false, mic: false })

  const setEqBand = (i, v) => setEq((s) => s.map((x, j) => (j === i ? v : x)))

  return (
    <div className="snd">
      <div className="snd-col">
        <div className="snd-card">
          <div className="snd-h">DSP stack</div>
          {DSP.map(([label, key], i) => (
            <div className="snd-row" key={key}>
              <div className="snd-info"><b>{label}</b><span>{key}</span></div>
              <button className={`vtoggle ${dsp[i] ? 'on' : ''}`} onClick={() => setDsp((s) => s.map((x, j) => (j === i ? !x : x)))}>{dsp[i] ? 'ON' : 'OFF'}</button>
            </div>
          ))}
        </div>

        <div className="snd-card">
          <div className="snd-h">3-band EQ <span className="clim-api">android.car.AUDIO_EQ_INDEX</span></div>
          <div className="eq3">
            {EQ_BANDS.map((b, i) => (
              <div className="eq3-band" key={b}>
                <input className="eq3-slider" type="range" min="0" max="10" value={eq[i]} onChange={(e) => setEqBand(i, +e.target.value)} orient="vertical" />
                <span className="eq3-val">{eq[i] - 5 > 0 ? '+' : ''}{eq[i] - 5}</span>
                <span className="eq3-label">{b}</span>
              </div>
            ))}
          </div>
        </div>
      </div>

      <div className="snd-col">
        <div className="snd-card">
          <div className="snd-h">Sound field <span className="clim-api">setSoundFieldValue()</span></div>
          <div className="field">
            <div className="field-grid">
              <div className="field-dot" style={{ left: `${50 + balance * 5}%`, top: `${50 - fade * 5}%` }} />
              <span className="field-l">L</span><span className="field-r">R</span>
              <span className="field-f">FRONT</span><span className="field-b">REAR</span>
            </div>
            <div className="field-sliders">
              <label>Balance <b>{balance === 0 ? 'C' : balance < 0 ? `L${-balance}` : `R${balance}`}</b></label>
              <input type="range" min="-9" max="9" value={balance} onChange={(e) => setBalance(+e.target.value)} />
              <label>Fade <b>{fade === 0 ? 'C' : fade > 0 ? `F${fade}` : `R${-fade}`}</b></label>
              <input type="range" min="-9" max="9" value={fade} onChange={(e) => setFade(+e.target.value)} />
            </div>
          </div>
        </div>

        <div className="snd-card">
          <div className="snd-h">Levels</div>
          <div className="lvl"><span>Speed-comp volume <code>SPEED_COMPENSATION_LEVEL</code></span>
            <div className="seg sm">{[0, 1, 2, 3].map((n) => <button key={n} className={`seg-item ${speedComp === n ? 'on' : ''}`} onClick={() => setSpeedComp(n)}>{n || 'Off'}</button>)}</div>
          </div>
          <div className="lvl"><span>Chime volume <code>setChimeVolume()</code> · {chime}</span>
            <input type="range" min="0" max="10" value={chime} onChange={(e) => setChime(+e.target.value)} /></div>
          <div className="lvl"><span>Max volume cap <code>setDefaultVolumeMax()</code> · {maxVol}</span>
            <input type="range" min="20" max="40" value={maxVol} onChange={(e) => setMaxVol(+e.target.value)} /></div>
          <div className="snd-row">
            <div className="snd-info"><b>New AVRCP stack</b><span>persist.bluetooth.enablenewavrcp</span></div>
            <button className={`vtoggle ${avrcp ? 'on' : ''}`} onClick={() => setAvrcp((v) => !v)}>{avrcp ? 'ON' : 'OFF'}</button>
          </div>
        </div>
      </div>

      <div className="snd-col">
        <div className="snd-card cap">
          <div className="snd-h">Audio capture <span className="cap-warn">AudioManager.setParameters</span></div>
          <div className="cap-note">Hidden diagnostic taps — dump live streams to file. Your own device; privacy-sensitive.</div>
          {[['BT call', 'bt', 'Dump_BT_CALL'], ['Media out', 'media', 'MediaOUT_Dump'], ['Mic in', 'mic', 'MicIn_Dump']].map(([label, k, param]) => (
            <div className="snd-row" key={k}>
              <div className="snd-info"><b>{label}</b><span>{param}=true</span></div>
              <button className={`vtoggle ${cap[k] ? 'rec' : ''}`} onClick={() => setCap((c) => ({ ...c, [k]: !c[k] }))}>{cap[k] ? 'REC' : 'OFF'}</button>
            </div>
          ))}
          <div className="snd-src">6-ch internal amp · AAC 5.1 · Renesas OMX (H.265/VP9 HW)</div>
        </div>
      </div>
    </div>
  )
}
