const SESSION_KEY = 'his-doctor-auth';

export function saveAuthSession(storage, session) {
  storage.setItem(SESSION_KEY, JSON.stringify(session));
}

export function loadAuthSession(storage) {
  try {
    const raw = storage.getItem(SESSION_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    storage.removeItem(SESSION_KEY);
    return null;
  }
}

export function clearAuthSession(storage) {
  storage.removeItem(SESSION_KEY);
}

export function getSessionKey() {
  return SESSION_KEY;
}
