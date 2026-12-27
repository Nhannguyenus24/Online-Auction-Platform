import { useEffect, useState } from 'react';
import {
  Alert,
  Container,
  Link,
  MenuItem,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { Link as RouterLink } from 'react-router-dom';
import { useTranslation } from '../../i18n/useTranslation';
import { adminApi } from '../../services/adminApi';

const PERIODS = [30, 90, 365];
const MINIMUMS = [3, 5, 10];

const SuspiciousBiddersPage = () => {
  const { t } = useTranslation();
  const [filter, setFilter] = useState({ days: 90, minAuctions: 5 });
  const [result, setResult] = useState({});

  useEffect(() => {
    let current = true;
    adminApi
      .getSuspiciousBidders(filter)
      .then((bidders) => current && setResult({ bidders }))
      .catch((error) => current && setResult({ error: error.response?.data?.message || 'Could not load the list' }));
    return () => {
      current = false;
    };
  }, [filter]);

  const select = (name, label, options, text) => (
    <TextField
      select
      size="small"
      label={label}
      value={filter[name]}
      onChange={(event) => setFilter({ ...filter, [name]: event.target.value })}
      sx={{ minWidth: 180 }}
    >
      {options.map((option) => (
        <MenuItem key={option} value={option}>
          {text(option)}
        </MenuItem>
      ))}
    </TextField>
  );

  const user = (id, name) => (
    <Link component={RouterLink} to={`/user/${id}`}>
      {name} (#{id})
    </Link>
  );

  return (
    <Container maxWidth="lg" sx={{ py: 4 }}>
      <Typography variant="h4" gutterBottom sx={{
        fontWeight: 700
      }}>{t('Suspicious bidders')}</Typography>
      <Typography
        sx={{
          color: "text.secondary",
          mb: 3
        }}>{t('Bidders who mostly bid on one seller\'s auctions and win at most one in ten. It may be a second account of the seller that pushes up prices, or just an unlucky fan: check before you act.')}</Typography>

      <Stack direction="row" spacing={2} sx={{ mb: 3 }}>
        {select('days', t('Ended in the last'), PERIODS, (days) => t('{n} days', { n: days }))}
        {select('minAuctions', t('Auctions together'), MINIMUMS, (count) => t('At least {n}', { n: count }))}
      </Stack>

      {result.error && <Alert severity="error">{t(result.error)}</Alert>}
      {result.bidders?.length === 0 && <Alert severity="success">{t('No suspicious bidders found.')}</Alert>}
      {result.bidders?.length > 0 && (
        <TableContainer component={Paper}>
          <Table>
            <TableHead>
              <TableRow>
                <TableCell>{t('Bidder')}</TableCell>
                <TableCell>{t('Seller')}</TableCell>
                <TableCell align="right">{t('Auctions of this seller')}</TableCell>
                <TableCell align="right">{t('Won')}</TableCell>
                <TableCell align="right">{t('Auctions in total')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {result.bidders.map((row) => (
                <TableRow key={`${row.sellerId}-${row.bidderId}`}>
                  <TableCell>{user(row.bidderId, row.bidderName)}</TableCell>
                  <TableCell>{user(row.sellerId, row.sellerName)}</TableCell>
                  <TableCell align="right">{row.sharedAuctions}</TableCell>
                  <TableCell align="right">{row.wonAuctions}</TableCell>
                  <TableCell align="right">{row.allAuctions}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
    </Container>
  );
};

export default SuspiciousBiddersPage;
