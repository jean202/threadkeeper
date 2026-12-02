import type { AppProps } from 'next/app';
import NavBar from '@/components/NavBar';
import ImportStatus from '@/components/ImportStatus';
import '@/styles/globals.css';

export default function App({ Component, pageProps }: AppProps) {
  return (
    <>
      <NavBar />
      <ImportStatus />
      <Component {...pageProps} />
    </>
  );
}
