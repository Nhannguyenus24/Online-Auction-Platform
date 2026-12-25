import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Login from '../pages/authentication/Login';
import { authApi } from '../utils/api';
import { renderPage } from './renderApp';

vi.mock('../components/ReCaptcha', () => ({
  default: ({ onChange }) => (
    <button type="button" onClick={() => onChange('token')}>
      captcha
    </button>
  ),
}));

test.each([
  ['/auth/login?returnTo=%2Fproduct%2F7', '/product/7'],
  ['/auth/login?returnTo=https%3A%2F%2Fevil.example', '/'],
])('after signing in at %s the user lands on %s', async (entry, expected) => {
  vi.spyOn(authApi, 'login').mockResolvedValue({ accessToken: 'abc', user: { id: 1, role: 'BIDDER' } });
  renderPage(<Login />, { path: '/auth/login', entry });
  await userEvent.type(screen.getByLabelText(/Email address/), 'user@example.com');
  await userEvent.type(screen.getByLabelText(/^Password/), 'secret123');
  await userEvent.click(screen.getByRole('button', { name: 'captcha' }));
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));
  await waitFor(() => expect(screen.getByTestId('path').textContent).toBe(expected), { timeout: 5000 });
});
