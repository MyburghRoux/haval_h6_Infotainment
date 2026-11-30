import { useState } from 'react'
import { motion } from 'framer-motion'

// Grounded in recon:
//  CarProperty 358614274 / 358614275  HVAC_TEMPERATURE_SET  float 16.0–32.0
//     areas 49 (driver / left) & 68 (passenger / right)
//  AptivCarSetting.setFanSpeed() / getFanSpeedSetStatus()
//  AptivConfigurationManager.setConfigSeatHeatingCoolingMassage()  (1..5)
//  def_vehicle_steer_wheel_heat_onoff

const T_MIN = 16
const T_MAX = 32
const clampT = (v) => Math.max(T_MIN, Math.min(T_MAX, v))

const AIRFLOW = [
  { id: 'face', label: 'Face' },
  { id: 'feet', label: 'Feet' },
  { id: 'face_feet', label: 'Face+Feet' },
  { id: 'defrost', label: 'Windshield' },
]

function TempDial({ zone, prop, area, value, onSet, locked }) {
  return (
    <div className="cz">
      <div className="cz-head">
        <span className="cz-zone">{zone}</span>
        <span className="cz-prop">#{prop} · area {area}</span>
      </div>
      <div className="cz-dial">
        <button className="cz-step" onClick={() => onSet(clampT(value - 0.5))} disabled={locked}>–</button>
        <div className="cz-temp">
          <span className="cz-val">{value.toFixed(1)}</span>
          <span className="cz-deg">°C</span>
        </div>
        <button className="cz-step" onClick={() => onSet(clampT(value + 0.5))} disabled={locked}>+</button>
      </div>
      <div className="cz-track">
        <div className="cz-fill" style={{ width: `${((value - T_MIN) / (T_MAX - T_MIN)) * 100}%` }} />
      </div>
    </div>
  )
}

function Stepper({ label, levels, value, onSet, sub }) {
  return (
    <div className="hc-step">
      <div className="hc-step-info"><b>{label}</b><span>{sub}</span></div>
      <div className="hc-seg">
        {Array.from({ length: levels + 1 }).map((_, i) => (
          <button key={i} className={`hc-seg-b ${i === value ? 'on' : ''} ${i === 0 ? 'off' : ''}`} onClick={() => onSet(i)}>
            {i === 0 ? 'Off' : i}
          </button>
        ))}
      </div>
    </div>
  )
}

export default function ClimateScreen() {
  const [driver, setDriver] = useState(21.5)
  const [passenger, setPassenger] = useState(22.0)
  const [sync, setSync] = useState(false)
  const [fan, setFan] = useState(4)
  const [ac, setAc] = useState(true)
  const [auto, setAuto] = useState(true)
  const [recirc, setRecirc] = useState(false)
  const [rearDefrost, setRearDefrost] = useState(false)
  const [airflow, setAirflow] = useState('face_feet')
  const [power, setPower] = useState(true)

  const [seatHeatD, setSeatHeatD] = useState(0)
  const [seatVentD, setSeatVentD] = useState(0)
  const [seatHeatP, setSeatHeatP] = useState(0)
  const [wheelHeat, setWheelHeat] = useState(false)

  const setDriverT = (v) => { setDriver(v); if (sync) setPassenger(v) }
  const setPassengerT = (v) => { setPassenger(v); if (sync) setDriver(v) }
  const toggleSync = () => {
    const n = !sync
    setSync(n)
    if (n) setPassenger(driver)
  }

  return (
    <div className={`clim ${!power ? 'off' : ''}`}>
      <div className="clim-main">
        {/* zones */}
        <div className="clim-zones">
          <TempDial zone="Driver" prop="358614274" area="49" value={driver} onSet={setDriverT} locked={!power} />
          <div className="clim-sync">
            <button className={`sync-btn ${sync ? 'on' : ''}`} onClick={toggleSync} disabled={!power}>SYNC</button>
          </div>
          <TempDial zone="Passenger" prop="358614275" area="68" value={passenger} onSet={setPassengerT} locked={!power} />
        </div>

        {/* fan + core */}
        <div className="clim-fan">
          <div className="clim-fan-head">
            <span>Fan speed</span>
            <span className="clim-api">AptivCarSetting.setFanSpeed()</span>
          </div>
          <div className="fan-bars">
            {Array.from({ length: 8 }).map((_, i) => (
              <button key={i} className={`fan-b ${i < fan ? 'on' : ''}`} onClick={() => setFan(i + 1)} disabled={!power}
                style={{ height: `${30 + i * 9}%` }} />
            ))}
          </div>
          <div className="clim-core">
            <button className={`core-b ${power ? 'on' : ''}`} onClick={() => setPower((v) => !v)}>{power ? 'ON' : 'OFF'}</button>
            <button className={`core-b ${auto ? 'on' : ''}`} onClick={() => setAuto((v) => !v)} disabled={!power}>AUTO</button>
            <button className={`core-b ${ac ? 'on' : ''}`} onClick={() => setAc((v) => !v)} disabled={!power}>A/C</button>
          </div>
        </div>
      </div>

      <div className="clim-side">
        {/* airflow + defrost */}
        <div className="clim-card">
          <div className="clim-card-h">Airflow</div>
          <div className="clim-flow">
            {AIRFLOW.map((a) => (
              <button key={a.id} className={`flow-b ${airflow === a.id ? 'on' : ''}`} onClick={() => setAirflow(a.id)} disabled={!power}>{a.label}</button>
            ))}
          </div>
          <div className="clim-toggles">
            <button className={`ctg ${recirc ? 'on' : ''}`} onClick={() => setRecirc((v) => !v)} disabled={!power}>Recirculate</button>
            <button className={`ctg ${rearDefrost ? 'on' : ''}`} onClick={() => setRearDefrost((v) => !v)} disabled={!power}>Rear defrost</button>
          </div>
        </div>

        {/* seats + wheel */}
        <div className="clim-card">
          <div className="clim-card-h">Seats &amp; wheel <span className="clim-api">setConfigSeatHeatingCoolingMassage()</span></div>
          <Stepper label="Driver seat heat" levels={3} value={seatHeatD} onSet={setSeatHeatD} sub="HI · heat 1–3" />
          <Stepper label="Driver seat vent" levels={3} value={seatVentD} onSet={setSeatVentD} sub="cool 1–3" />
          <Stepper label="Passenger seat heat" levels={3} value={seatHeatP} onSet={setSeatHeatP} sub="heat 1–3" />
          <div className="hc-step">
            <div className="hc-step-info"><b>Steering-wheel heat</b><span>def_vehicle_steer_wheel_heat_onoff</span></div>
            <button className={`vtoggle ${wheelHeat ? 'on' : ''}`} onClick={() => setWheelHeat((v) => !v)} disabled={!power}>{wheelHeat ? 'ON' : 'OFF'}</button>
          </div>
        </div>
      </div>

      <div className="clim-bridge">
        <span className="clim-bridge-dot" />
        Live bridge → <b>CarPropertyManager.setFloatProperty(HVAC_TEMPERATURE_SET, area, °C)</b> · range 16.0–32.0 · fan &amp; seats via Aptiv car API (platform-signed build)
      </div>
    </div>
  )
}
