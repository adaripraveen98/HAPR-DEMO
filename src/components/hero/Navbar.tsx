import React from 'react';

interface NavbarProps {
  onRunRepair?: () => void;
  onOpenModal?: (title: string, content: string) => void;
  onGetStarted?: () => void;
  isRunning?: boolean;
}

export const Navbar: React.FC<NavbarProps> = ({ onRunRepair, onOpenModal, onGetStarted, isRunning }) => {
  const navItems = [
    { label: 'OVERVIEW', id: 'nav-overview' },
    { label: 'DOCS', id: 'nav-docs' },
    { label: 'DEMO', id: 'nav-demo' },
    { label: 'GITHUB', id: 'nav-github' },
  ];

  const handleNavClick = (item: string) => {
    if (onOpenModal) {
      if (item === 'GITHUB') {
        onOpenModal('GitHub Repository', 'HAPR (Hierarchical Adaptive Program Repair) framework code, benchmarks, and experiment suites.');
      } else if (item === 'DOCS') {
        onOpenModal('Documentation', 'Comprehensive documentation for HAPR benchmark runners, operators, fitness evaluators, and mutation strategies.');
      } else if (item === 'OVERVIEW') {
        onOpenModal('HAPR Overview', 'An automated program repair pipeline designed to generate, validate, and evolve survival-proof code solutions.');
      } else {
        onOpenModal('Interactive Demo', 'Explore benchmark bug isolation and adaptive repair operators in real time.');
      }
    }
  };

  return (
    <header className="w-full pt-6 sm:pt-8 pb-4 px-6 sm:px-10 lg:px-16 relative z-10" id="hapr-header">
      <div className="max-w-[1400px] mx-auto flex items-center justify-between">
        {/* Left: Brand Logo */}
        <div className="flex items-center">
          <a
            href="#"
            id="brand-logo"
            className="text-white font-extrabold text-2xl sm:text-3xl tracking-tight hover:opacity-90 transition-opacity"
          >
            HAPR
          </a>
        </div>

        {/* Center: Navigation Links */}
        <nav className="hidden md:flex items-center gap-2.5 lg:gap-3" id="main-navigation">
          {navItems.map((item) => (
            <button
              key={item.label}
              id={item.id}
              onClick={() => handleNavClick(item.label)}
              className="px-4 py-1.5 text-[11px] lg:text-xs font-semibold tracking-wider text-neutral-300 hover:text-white uppercase rounded-lg border border-white/[0.08] hover:border-white/[0.2] bg-black/40 backdrop-blur-md transition-all duration-200 cursor-pointer shadow-sm"
            >
              {item.label}
            </button>
          ))}
        </nav>

        {/* Right: CTA Actions */}
        <div className="flex items-center gap-3">
          {onGetStarted && (
            <button
              id="nav-btn-get-started"
              onClick={onGetStarted}
              className="hidden sm:inline-flex px-4 py-2 text-xs font-semibold tracking-wider text-neutral-200 hover:text-white uppercase rounded-lg border border-white/20 hover:border-[#f4058d]/50 bg-black/40 hover:bg-white/[0.08] backdrop-blur-md transition-all duration-200 cursor-pointer"
            >
              Get Started
            </button>
          )}
          <button
            id="nav-btn-run-repair"
            onClick={onRunRepair}
            className={`px-5 sm:px-6 py-2 sm:py-2.5 bg-[#f4058d] hover:bg-[#e00480] text-white text-[11px] sm:text-xs font-bold tracking-wider uppercase rounded-lg shadow-[0_0_22px_rgba(244,5,141,0.55)] hover:shadow-[0_0_28px_rgba(244,5,141,0.8)] transition-all duration-200 cursor-pointer active:scale-95 ${
              isRunning ? 'ring-2 ring-white/60 animate-pulse' : ''
            }`}
          >
            {isRunning ? 'REPAIRING...' : 'RUN REPAIR'}
          </button>
        </div>
      </div>
    </header>
  );
};

