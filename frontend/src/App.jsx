import React, { useEffect, useState } from 'react';

const API_BASE = '/api/v1';

async function apiFetch(path, options = {}) {
  const res = await fetch(`${API_BASE}${path}`, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options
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
  const [startTime, setStartTime] = useState('2027-01-11T03:00:00Z');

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
        `/availability?dealershipId=${dealershipId}&serviceTypeId=${serviceTypeId}&startTime=${encodeURIComponent(startTime)}`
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
        body: JSON.stringify({ dealershipId, customerId, vehicleId, serviceTypeId, startTime })
      });
      setMessage(`Booked ${created.id} (${created.technician.name} / ${created.serviceBay.name})`);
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

  return (
    <div style={{ fontFamily: 'system-ui, sans-serif', maxWidth: 960, margin: '2rem auto', padding: '0 1rem' }}>
      <h1>Unified Service Scheduler</h1>
      {error && <div style={{ background: '#fee2e2', color: '#991b1b', padding: 12, marginBottom: 12 }}>{error}</div>}
      {message && <div style={{ background: '#dcfce7', color: '#166534', padding: 12, marginBottom: 12 }}>{message}</div>}

      <section style={{ border: '1px solid #ddd', padding: 16, borderRadius: 8, marginBottom: 24 }}>
        <h2>Book Appointment</h2>
        <form onSubmit={handleBook} style={{ display: 'grid', gap: 10 }}>
          <label>Dealership:
            <select value={dealershipId} onChange={(e) => setDealershipId(e.target.value)} style={{ marginLeft: 8 }}>
              {dealerships.map((d) => <option key={d.id} value={d.id}>{d.name} ({d.timezone})</option>)}
            </select>
          </label>
          <label>Customer:
            <select value={customerId} onChange={(e) => setCustomerId(e.target.value)} style={{ marginLeft: 8 }}>
              {customers.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </label>
          <label>Vehicle:
            <select value={vehicleId} onChange={(e) => setVehicleId(e.target.value)} style={{ marginLeft: 8 }}>
              {vehicles.map((v) => <option key={v.id} value={v.id}>{v.make} {v.model} ({v.registrationNumber})</option>)}
            </select>
          </label>
          <label>Service Type:
            <select value={serviceTypeId} onChange={(e) => setServiceTypeId(e.target.value)} style={{ marginLeft: 8 }}>
              {serviceTypes.map((s) => <option key={s.id} value={s.id}>{s.name} ({s.durationMinutes} min)</option>)}
            </select>
          </label>
          <label>Start Time (ISO-8601 UTC):
            <input value={startTime} onChange={(e) => setStartTime(e.target.value)} style={{ marginLeft: 8, width: 240 }} />
          </label>
          <div style={{ display: 'flex', gap: 8 }}>
            <button type="button" onClick={handleCheckAvailability}>Check Availability</button>
            <button type="submit">Book Appointment</button>
          </div>
        </form>
        {availability && (
          <pre style={{ background: '#f8fafc', padding: 10, marginTop: 12 }}>
            {JSON.stringify(availability, null, 2)}
          </pre>
        )}
      </section>

      <section>
        <h2>Appointments</h2>
        <table border="1" cellPadding="8" style={{ width: '100%', borderCollapse: 'collapse' }}>
          <thead>
            <tr>
              <th>Service</th><th>Status</th><th>Technician</th><th>Bay</th><th>Start</th><th>Actions</th>
            </tr>
          </thead>
          <tbody>
            {appointments.map((a) => (
              <tr key={a.id}>
                <td>{a.serviceSnapshot?.name} ({a.serviceSnapshot?.durationMinutes}m)</td>
                <td>{a.status}</td>
                <td>{a.technician?.name}</td>
                <td>{a.serviceBay?.name}</td>
                <td>{a.startTime}</td>
                <td style={{ display: 'flex', gap: 4, flexWrap: 'wrap' }}>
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
            ))}
          </tbody>
        </table>
      </section>

      {history && (
        <section style={{ marginTop: 24 }}>
          <h3>Audit History ({history.id})</h3>
          <pre style={{ background: '#f8fafc', padding: 12 }}>{JSON.stringify(history.events, null, 2)}</pre>
        </section>
      )}
    </div>
  );
}
