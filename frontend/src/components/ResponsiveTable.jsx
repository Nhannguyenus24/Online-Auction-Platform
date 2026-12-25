import { TableContainer } from '@mui/material';

/**
 * Wraps a MUI <Table>. On phones every row becomes a card, and each cell shows
 * its `data-label` next to the value. Cells without a label use the full width.
 */
const ResponsiveTable = ({ children, sx, ...other }) => (
  <TableContainer
    sx={(theme) => ({
      [theme.breakpoints.down('md')]: {
        '& thead': { display: 'none' },
        '& table, & tbody, & tr, & td': { display: 'block', width: '100%' },
        '& tbody tr': {
          borderBottom: `1px solid ${theme.palette.divider}`,
          padding: theme.spacing(1.5, 1),
        },
        '& tbody td': {
          border: 0,
          padding: theme.spacing(0.75, 1),
          textAlign: 'left',
        },
        '& tbody td[data-label]': {
          display: 'flex',
          flexDirection: 'row', // MUI reverses right-aligned cells
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: theme.spacing(2),
          textAlign: 'right',
        },
        '& tbody td[data-label]::before': {
          content: 'attr(data-label)',
          color: theme.palette.text.secondary,
          fontSize: '0.8125rem',
          flexShrink: 0,
        },
      },
      ...sx,
    })}
    {...other}
  >
    {children}
  </TableContainer>
);

export default ResponsiveTable;
