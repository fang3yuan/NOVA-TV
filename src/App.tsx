import React from 'react';
import { TvSimulator } from './components/TvSimulator';

export function App() {
  return (
    <div dir="rtl" className="min-h-screen bg-[#07070D] text-[#F4F3FA] font-sans">
      <main className="max-w-[1440px] mx-auto px-4 sm:px-6 py-4 sm:py-6">
        <TvSimulator />
      </main>
    </div>
  );
}
export default App;
