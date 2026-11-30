import { useState } from 'react'
import { motion } from 'framer-motion'

const TABS = ['Provisioning', 'Driver Assist', 'System', 'DTC']

// Decoded from AptivConfigurationManager (GwmEngineerMode.apk)
const PROV = [
  { key: 'Omniview / 360', api: 'setConfigOmniviewSystem', opts: ['None', '360 surround'], val: 1 },
  { key: 'Reversing camera', api: 'setConfigReverseVideo', opts: ['None', 'Camera', '+ static lines', '+ dynamic lines'], val: 3 },
  { key: 'Seats', api: 'setConfigSeatHeatingCoolingMassage', opts: ['Heat', 'Vent', 'Massage', 'Heat+Vent', 'Heat+Vent+Massage'], val: 3 },
  { key: 'Speakers / amp', api: 'setConfigSpeakerAmplifier', opts: ['6 spk', '8 spk', '10 spk', 'Ext amp + brand'], val: 1 },
  { key: 'Wireless CarPlay', api: 'setConfigCarplayWirelessEnable', opts: ['Off', 'On'], val: 1 },
  { key: 'Android Auto', api: 'setConfigAndroidAutoEnable', opts: ['Off', 'On'], val: 1 },
  { key: 'Drive side', api: 'setConfigDriveHandleType', opts: ['LHD', 'RHD'], val: 1 },
]

// Raw technician timing/calibration values (def_vehicle_*) — NOT on/off
const DELAY = [
  ['Turn→multi-mode delay', 'def_vehicle_eps_steering_mode', 3000],
  ['Smart start/stop', 'def_vehicle_smart_start_stop_onoff', 1000],
  ['Wireless charging', 'def_vehicle_wireless_power_charger_onoff', 1000],
  ['HUD switch', 'def_vehicle_hud_onoff', 500],
  ['HUD height', 'def_vehicle_hud_hight', 500],
  ['Steering-wheel heat', 'def_vehicle_steer_wheel_heat_onoff', 1000],
  ['Forward assist', 'def_vehicle_forward_assist_support', 1000],
  ['Lateral (blind-spot) assist', 'def_vehicle_side_assist', 1000],
  ['Lane assist', 'def_vehicle_lane_support', 1000],
  ['Traffic-sign info', 'def_vehicle_traffic_sign_onoff', 1000],
  ['Expert ESP mode', 'def_expert_esp_mode', 760],
  ['Expert driver mode', 'def_expert_driver_mode', 300],
]

const SYS = [
  ['Fingerprint', 'APTIV/gwmv3/gwmv3:9/PQ2A.190405.003-RELtest-r8a7795/…:userdebug/test-keys'],
  ['Signing cert', 'AOSP platform test-key · serial b3998086d056cffa'],
  ['SoC / board', 'Renesas R-Car H3 r8a7795 · salvator-x'],
  ['Android', '9 (API 28) · arm64-v8a · 160 dpi'],
  ['VIN', 'LGWFF6A58MH958839'],
  ['Software', 'S018A02XKN11003 · part 7901105XKN11A'],
]

const SYS_FLAGS = [
  { label: 'adb root', val: 'uid=0 · u:r:su:s0', ok: true },
  { label: 'adb auth', val: 'none (ro.adb.secure unset)', ok: true },
  { label: 'platform signing', val: 'public test-key → buildable', ok: true },
  { label: 'SELinux', val: 'enforcing', ok: false },
  { label: 'dm-verity / AVB', val: 'locked', ok: false },
  { label: 'bootloader', val: 'oem_unlock=0', ok: false },
]

const DTCS = [
  ['P0303', 'Cylinder 3 misfire detected'],
  ['C1521', 'Front left wheel-speed sensor intermittent'],
  ['U0121', 'Lost comms with ABS control module'],
]

function Segmented({ opts, val, onPick }) {
  return (
    <div className="seg">
      {opts.map((o, i) => (
        <button key={o} className={`seg-item ${i === val ? 'on' : ''}`} onClick={() => onPick(i)}>{o}</button>
      ))}
    </div>
  )
}

export default function EngineerScreen() {
  const [tab, setTab] = useState('Provisioning')
  const [prov, setProv] = useState(() => PROV.map((p) => p.val))
  const [dtcState, setDtcState] = useState('idle') // idle | scanning | done
  const [cleared, setCleared] = useState(false)

  const scan = () => {
    setDtcState('scanning'); setCleared(false)
    setTimeout(() => setDtcState('done'), 1800)
  }

  return (
    <div className="eng">
      <div className="eng-head">
        <div>
          <div className="eng-title"><span className="eng-badge">ENGINEER</span> com.gwmv3.engineermode</div>
          <div className="eng-note">Decoded from pulled firmware · writes gated behind a platform-signed app</div>
        </div>
        <div className="eng-tabs">
          {TABS.map((t) => (
            <button key={t} className={`eng-tab ${tab === t ? 'on' : ''}`} onClick={() => setTab(t)}>{t}</button>
          ))}
        </div>
      </div>

      <motion.div key={tab} className="eng-body" initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.2 }}>
        {tab === 'Provisioning' && (
          <div className="prov-grid">
            {PROV.map((p, i) => (
              <div className="prov-row" key={p.key}>
                <div className="prov-info">
                  <span className="prov-key">{p.key}</span>
                  <span className="prov-api">{p.api}()</span>
                </div>
                <Segmented opts={p.opts} val={prov[i]} onPick={(v) => setProv((s) => s.map((x, j) => (j === i ? v : x)))} />
              </div>
            ))}
            <div className="prov-foot">Clean enums via <b>AptivConfigurationManager</b> → map to <b>CUSTOMER_CONFIG_*</b>. Only effective where the hardware is fitted.</div>
          </div>
        )}

        {tab === 'Driver Assist' && (
          <div className="delay-wrap">
            <div className="delay-warn">⚠ These <b>def_vehicle_*</b> keys are raw technician timing/calibration values (meaning lives in the ESP firmware) — <b>not</b> on/off switches. Shown read-only; blind writes affect real ADAS/drivetrain behaviour.</div>
            <div className="delay-grid">
              {DELAY.map(([label, key, v]) => (
                <div className="delay-row" key={key}>
                  <span className="delay-label">{label}</span>
                  <span className="delay-key">{key}</span>
                  <span className="delay-val">{v}</span>
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'System' && (
          <div className="sys-wrap">
            <div className="sys-info">
              {SYS.map(([k, v]) => (
                <div className="sys-row" key={k}><span className="sys-k">{k}</span><span className="sys-v">{v}</span></div>
              ))}
            </div>
            <div className="sys-flags">
              {SYS_FLAGS.map((f) => (
                <div className={`sflag ${f.ok ? 'ok' : 'no'}`} key={f.label}>
                  <span className="sflag-dot" />
                  <div><b>{f.label}</b><span>{f.val}</span></div>
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'DTC' && (
          <div className="dtc2">
            <div className="dtc2-bar">
              <div className="dtc2-sub">CarDiagnosticManager · live read, no dongle</div>
              <div className="dtc2-actions">
                <button className="btn" onClick={scan} disabled={dtcState === 'scanning'}>
                  {dtcState === 'scanning' ? 'Scanning…' : 'Scan DTCs'}
                </button>
                <button className="btn ghost" disabled={dtcState !== 'done' || cleared} onClick={() => setCleared(true)}>Clear codes</button>
              </div>
            </div>
            <div className="dtc2-body">
              {dtcState === 'idle' && <div className="dtc-idle">Press “Scan DTCs” to read stored codes.</div>}
              {dtcState === 'scanning' && <div className="dtc-scan"><span className="spinner big" />Reading ECUs over SOME/IP…</div>}
              {dtcState === 'done' && cleared && <div className="dtc-none">✓ No codes — cleared</div>}
              {dtcState === 'done' && !cleared && (
                <div className="dtc-list">
                  {DTCS.map(([code, desc]) => (
                    <div className="dtc-row" key={code}>
                      <span className="dtc-code">{code}</span>
                      <span className="dtc-desc">{desc}</span>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}
      </motion.div>
    </div>
  )
}
