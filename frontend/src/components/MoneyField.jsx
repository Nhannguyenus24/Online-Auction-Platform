import { InputAdornment, TextField } from '@mui/material';
import { formatNumber } from '../utils/formatNumber';

/** VND input that groups thousands while typing. `value` and `onChange` use plain digits. */
const MoneyField = ({ value, onChange, ...other }) => (
  <TextField
    {...other}
    value={value === '' || value === null || value === undefined ? '' : formatNumber(Number(value))}
    onChange={(event) => onChange(event.target.value.replace(/\D/g, '').slice(0, 15))}
    slotProps={{
      htmlInput: { inputMode: 'numeric', autoComplete: 'off' },
      input: { endAdornment: <InputAdornment position="end">₫</InputAdornment> },
    }}
  />
);

export default MoneyField;
