import React, { useEffect, useState } from 'react';

const API_BASE = '/api/v1';

const STATUS_COLORS = {
  CONFIRMED: { bg: '#dbeafe', text: '#1e40af' },
  IN_PROGRESS: { bg: '#fef3c7', text: '#92400e' },
  COMPLETED: { bg: '#dcfce7', text: '#166534' },
  CANCELLED: { bg: '#f1f5f9', text: '#475569' },
  NO_SHOW: { bg: '#fee2e2', text: '#991b1b' }
};

async function apiFetch(path, options = {}) {
  const { headers, ...rest } = options;
  const res = await fetch(`${API_BASE}${path}`, {
    ...rest,
    headers: { 'Content-Type': 'application/json', ...(headers || {}) }
  });
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    throw new Error(data?.detail || data?.message || `HTTP ${res.status}`);
  }
  return data;
}

export default function App() {
  const [dealerships, setDealerships] = useState([]);
  const [dealershipId, setDealershipId] = useState('');
  const [customers, setCustomers] = useState([]);
  const [customerId, setCustomerId] = useState('');
  const [vehicles, setVehicles] = useState([]);
  const [vehicleId, setVehicleId] = useState('');
  const [serviceTypes, setServiceTypes] = useState([]);
  const [serviceTypeId, setServiceTypeId] = useState('');
  const [localDateTime, setLocalDateTime] = useState('2027-01-11T10:00');

  const [availability, setAvailability] = useState(null);
  const [appointments, setAppointments] = useState([]);
  const [history, setHistory] = useState(null);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  useEffect(() => {
    apiFetch('/dealerships').then((list) => {
      setDealerships(list);
      if (list.length > 0) setDealershipId(list[0].id);
    }).catch((e) => setError(e.message));
  }, []);

  useEffect(() => {
    if (!dealershipId) return;
    setAvailability(null);
    setHistory(null);
    Promise.all([
      apiFetch(`/dealerships/${dealershipId}/customers`),
      apiFetch(`/dealerships/${dealershipId}/service-types`),
      apiFetch(`/appointments?dealershipId=${dealershipId}`)
    ]).then(([custs, services, appts]) => {
      setCustomers(custs);
      setCustomerId(custs[0]?.id || '');
      setServiceTypes(services);
      setServiceTypeId(services[0]?.id || '');
      setAppointments(appts.content || []);
    }).catch((e) => setError(e.message));
  }, [dealershipId]);

  useEffect(() => {
    if (!customerId) {
      setVehicles([]);
      setVehicleId('');
      return;
    }
    apiFetch(`/customers/${customerId}/vehicles`).then((list) => {
      setVehicles(list);
      setVehicleId(list[0]?.id || '');
    }).catch((e) => setError(e.message));
  }, [customerId]);

  const toUtcIso = () => new Date(localDateTime).toISOString();

  const formatLocalTime = (isoString) => {
    if (!isoString) return '';
    return new Date(isoString).toLocaleString(undefined, {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      hour12: false
    });
  };

  const refreshAppointments = async () => {
    if (!dealershipId) return;
    const appts = await apiFetch(`/appointments?dealershipId=${dealershipId}`);
    setAppointments(appts.content || []);
  };

  const handleCheckAvailability = async () => {
    setError('');
    setMessage('');
    try {
      const res = await apiFetch(
        `/availability?dealershipId=${dealershipId}&serviceTypeId=${serviceTypeId}&startTime=${encodeURIComponent(toUtcIso())}`
      );
      setAvailability(res);
    } catch (e) {
      setError(e.message);
    }
  };

  const handleBook = async (e) => {
    e.preventDefault();
    setError('');
    setMessage('');
    try {
      const created = await apiFetch('/appointments', {
        method: 'POST',
        headers: { 'Idempotency-Key': crypto.randomUUID() },
        body: JSON.stringify({
          dealershipId,
          customerId,
          vehicleId,
          serviceTypeId,
          startTime: toUtcIso()
        })
      });
      setMessage(`Confirmed ${created.serviceSnapshot?.name} with ${created.technician.name} in ${created.serviceBay.name}`);
      await refreshAppointments();
    } catch (e) {
      setError(e.message);
    }
  };

  const handleCancel = async (id) => {
    setError('');
    try {
      await apiFetch(`/appointments/${id}/cancel`, {
        method: 'PATCH',
        headers: { 'Idempotency-Key': crypto.randomUUID() },
        body: JSON.stringify({ reason: 'Cancelled via Demo UI' })
      });
      await refreshAppointments();
    } catch (e) {
      setError(e.message);
    }
  };

  const handleStatus = async (id, status) => {
    setError('');
    try {
      await apiFetch(`/appointments/${id}/status`, {
        method: 'PATCH',
        headers: { 'Idempotency-Key': crypto.randomUUID() },
        body: JSON.stringify({ status })
      });
      await refreshAppointments();
    } catch (e) {
      setError(e.message);
    }
  };

  const handleViewHistory = async (id) => {
    setError('');
    try {
      const events = await apiFetch(`/appointments/${id}/history`);
      setHistory({ id, events });
    } catch (e) {
      setError(e.message);
    }
  };

  const cardStyle = {
    background: '#ffffff',
    border: '1px solid #e2e8f0',
    borderRadius: 12,
    padding: 20,
    boxShadow: '0 1px 3px rgba(0,0,0,0.06)'
  };

  const inputStyle = {
    width: '100%',
    padding: '8px 10px',
    borderRadius: 6,
    border: '1px solid #cbd5e1',
    marginTop: 4,
    boxSizing: 'border-box'
  };

  return (
    <div style={{ fontFamily: 'Inter, system-ui, sans-serif', background: '#f8fafc', minHeight: '100vh', padding: '24px' }}>
      <div style={{ maxWidth: 1200, margin: '0 auto' }}>
        <header style={{ marginBottom: 24, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <div>
            <h1 style={{ margin: 0, fontSize: 24, color: '#0f172a' }}>Unified Service Scheduler</h1>
            <p style={{ margin: '4px 0 0', color: '#64748b', fontSize: 14 }}>
              Dealership Service Booking • Pessimistic Resource Locking • Redis Idempotency
            </p>
          </div>
          <select
            value={dealershipId}
            onChange={(e) => setDealershipId(e.target.value)}
            style={{ padding: '8px 12px', borderRadius: 8, border: '1px solid #cbd5e1', fontWeight: 500 }}
          >
            {dealerships.map((d) => (
              <option key={d.id} value={d.id}>{d.name} ({d.timezone})</option>
            ))}
          </select>
        </header>

        {error && (
          <div style={{ background: '#fee2e2', color: '#991b1b', padding: 12, borderRadius: 8, marginBottom: 16 }}>
            {error}
          </div>
        )}
        {message && (
          <div style={{ background: '#dcfce7', color: '#166534', padding: 12, borderRadius: 8, marginBottom: 16 }}>
            {message}
          </div>
        )}

        <div style={{ display: 'grid', gridTemplateColumns: '380px 1fr', gap: 24, alignItems: 'start' }}>
          <section style={cardStyle}>
            <h2 style={{ marginTop: 0, fontSize: 18, color: '#0f172a' }}>New Appointment</h2>
            <form onSubmit={handleBook} style={{ display: 'grid', gap: 12 }}>
              <label style={{ fontSize: 13, fontWeight: 500, color: '#334155' }}>
                Customer
                <select value={customerId} onChange={(e) => setCustomerId(e.target.value)} style={inputStyle}>
                  {customers.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                </select>
              </label>

              <label style={{ fontSize: 13, fontWeight: 500, color: '#334155' }}>
                Vehicle
                <select value={vehicleId} onChange={(e) => setVehicleId(e.target.value)} style={inputStyle}>
                  {vehicles.map((v) => (
                    <option key={v.id} value={v.id}>{v.make} {v.model} ({v.registrationNumber})</option>
                  ))}
                </select>
              </label>

              <label style={{ fontSize: 13, fontWeight: 500, color: '#334155' }}>
                Service Type
                <select value={serviceTypeId} onChange={(e) => setServiceTypeId(e.target.value)} style={inputStyle}>
                  {serviceTypes.map((s) => (
                    <option key={s.id} value={s.id}>{s.name} ({s.durationMinutes} min)</option>
                  ))}
                </select>
              </label>

              <label style={{ fontSize: 13, fontWeight: 500, color: '#334155' }}>
                Start Date & Time (Local)
                <input
                  type="datetime-local"
                  value={localDateTime}
                  onChange={(e) => setLocalDateTime(e.target.value)}
                  style={inputStyle}
                />
              </label>

              <div style={{ display: 'flex', gap: 8, marginTop: 4 }}>
                <button
                  type="button"
                  onClick={handleCheckAvailability}
                  style={{ flex: 1, padding: '9px 12px', borderRadius: 6, border: '1px solid #cbd5e1', background: '#fff', cursor: 'pointer' }}
                >
                  Check Availability
                </button>
                <button
                  type="submit"
                  style={{ flex: 1, padding: '9px 12px', borderRadius: 6, border: 'none', background: '#2563eb', color: '#fff', fontWeight: 600, cursor: 'pointer' }}
                >
                  Book Slot
                </button>
              </div>
            </form>

            {availability && (
              <div style={{ marginTop: 16, padding: 12, borderRadius: 8, background: availability.available ? '#f0fdf4' : '#fef2f2', fontSize: 13 }}>
                <div><strong>Available:</strong> {availability.available ? 'Yes' : 'No'}</div>
                <div><strong>Duration:</strong> {availability.durationMinutes} min</div>
                <div><strong>Technicians:</strong> {availability.availableTechnicians} • <strong>Bays:</strong> {availability.availableServiceBays}</div>
                <div><strong>Business Hours:</strong> {availability.withinBusinessHours ? 'Within 08:00–20:00' : 'Outside hours'}</div>
              </div>
            )}
          </section>

          <div style={{ display: 'grid', gap: 24 }}>
            <section style={cardStyle}>
              <h2 style={{ marginTop: 0, fontSize: 18, color: '#0f172a' }}>Appointments ({appointments.length})</h2>
              <div style={{ overflowX: 'auto' }}>
                <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 13 }}>
                  <thead>
                    <tr style={{ borderBottom: '2px solid #e2e8f0', textAlign: 'left', color: '#475569' }}>
                      <th style={{ padding: '8px 6px' }}>Service</th>
                      <th style={{ padding: '8px 6px' }}>Status</th>
                      <th style={{ padding: '8px 6px' }}>Technician</th>
                      <th style={{ padding: '8px 6px' }}>Bay</th>
                      <th style={{ padding: '8px 6px' }}>Start (Local)</th>
                      <th style={{ padding: '8px 6px' }}>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {appointments.length === 0 && (
                      <tr><td colSpan="6" style={{ padding: 16, textAlign: 'center', color: '#94a3b8' }}>No appointments yet.</td></tr>
                    )}
                    {appointments.map((a) => {
                      const badge = STATUS_COLORS[a.status] || { bg: '#f1f5f9', text: '#334155' };
                      return (
                        <tr key={a.id} style={{ borderBottom: '1px solid #f1f5f9' }}>
                          <td style={{ padding: '10px 6px', fontWeight: 500 }}>
                            {a.serviceSnapshot?.name} <span style={{ color: '#64748b' }}>({a.serviceSnapshot?.durationMinutes}m)</span>
                          </td>
                          <td style={{ padding: '10px 6px' }}>
                            <span style={{ background: badge.bg, color: badge.text, padding: '3px 8px', borderRadius: 999, fontSize: 11, fontWeight: 600 }}>
                              {a.status}
                            </span>
                          </td>
                          <td style={{ padding: '10px 6px' }}>{a.technician?.name}</td>
                          <td style={{ padding: '10px 6px' }}>{a.serviceBay?.name}</td>
                          <td style={{ padding: '10px 6px', color: '#475569' }}>
                            {formatLocalTime(a.startTime)} – {formatLocalTime(a.endTime).split(', ').pop()}
                          </td>
                          <td style={{ padding: '10px 6px', display: 'flex', gap: 4, flexWrap: 'wrap' }}>
                            {a.status === 'CONFIRMED' && (
                              <>
                                <button onClick={() => handleStatus(a.id, 'IN_PROGRESS')}>Start</button>
                                <button onClick={() => handleStatus(a.id, 'NO_SHOW')}>No-Show</button>
                                <button onClick={() => handleCancel(a.id)}>Cancel</button>
                              </>
                            )}
                            {a.status === 'IN_PROGRESS' && (
                              <button onClick={() => handleStatus(a.id, 'COMPLETED')}>Complete</button>
                            )}
                            <button onClick={() => handleViewHistory(a.id)}>History</button>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>

            {history && (
              <section style={cardStyle}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <h3 style={{ margin: 0, fontSize: 16 }}>Audit History ({history.id})</h3>
                  <button onClick={() => setHistory(null)}>Close</button>
                </div>
                <pre style={{ background: '#f8fafc', padding: 12, borderRadius: 8, overflowX: 'auto', fontSize: 12, marginTop: 12 }}>
                  {JSON.stringify(history.events, null, 2)}
                </pre>
              </section>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
