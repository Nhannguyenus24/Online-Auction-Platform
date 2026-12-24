import axios from 'axios';
import { getFreshAccessToken } from '../utils/axios';

const baseURL = import.meta.env.VITE_CHAT_API_URL || 'http://localhost:8085';

const chatApi = axios.create({
  baseURL,
  headers: {
    'Content-Type': 'application/json',
  },
  withCredentials: false,
});

chatApi.interceptors.request.use(async (config) => {
  config.headers.Authorization = `Bearer ${await getFreshAccessToken()}`;
  return config;
});

export const getMessagesByOrder = async (orderId) => {
  const { data } = await chatApi.get(`/api/chat/${orderId}/messages`);
  return data;
};

export const getConversations = async (userRole) => {
  const { data } = await chatApi.get('/api/chat/conversations', {
    params: { userRole },
  });
  return data;
};

export const markConversationAsRead = async (orderId) => {
  await chatApi.post(`/api/chat/${orderId}/mark-read`);
};

export default chatApi;

