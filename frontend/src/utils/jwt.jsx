import axiosInstance from './axios';
import { decodeJwt } from 'jose';

// ----------------------------------------------------------------------

/**
 * What the token says about the user, to show while the profile cannot be loaded.
 * Only the server can check the signature, and it does so for every request.
 */
const getPayload = (accessToken) => {
  try {
    return decodeJwt(accessToken);
  } catch {
    return null;
  }
};

const setSession = (accessToken) => {
  if (accessToken) {
    localStorage.setItem('accessToken', accessToken);
    axiosInstance.defaults.headers.common.Authorization = `Bearer ${accessToken}`;
  } else {
    localStorage.removeItem('accessToken');
    delete axiosInstance.defaults.headers.common.Authorization;
  }
};

export { setSession, getPayload };
