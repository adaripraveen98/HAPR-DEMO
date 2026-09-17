import React, { useState, useRef, useEffect } from 'react';
import { 
  ArrowLeft, 
  Lock, 
  Mail, 
  Eye, 
  EyeOff, 
  Sparkles, 
  CheckCircle2, 
  ShieldCheck, 
  Github, 
  KeyRound,
  Terminal,
  Loader2,
  Check,
  User
} from 'lucide-react';
import { DotPyramid } from './DotPyramid';

interface LoginPageProps {
  onBackToHome: () => void;
}

export const LoginPage: React.FC<LoginPageProps> = ({ onBackToHome }) => {
  const [isSignUp, setIsSignUp] = useState(false);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fullName, setFullName] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [loginSuccess, setLoginSuccess] = useState(false);
  const [statusMessage, setStatusMessage] = useState('');

  const videoRef = useRef<HTMLVideoElement>(null);

  useEffect(() => {
    if (videoRef.current) {
      videoRef.current.play().catch(() => {
        // Autoplay policy handled silently
      });
    }
  }, []);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!email || !password) return;

    setIsLoading(true);
    setLoginSuccess(false);
    setStatusMessage('Authenticating developer credentials...');

    setTimeout(() => {
      setStatusMessage('Validating AST repair session tokens...');
    }, 900);

    setTimeout(() => {
      setIsLoading(false);
      setLoginSuccess(true);
      setStatusMessage(isSignUp ? 'Account initialized! Redirecting to HAPR Console...' : 'Authentication successful! Session granted.');
    }, 1900);
  };

  const handleOAuthLogin = (provider: string) => {
    setIsLoading(true);
    setLoginSuccess(false);
    setStatusMessage(`Connecting to ${provider} OAuth gateway...`);
    
    setTimeout(() => {
      setIsLoading(false);
      setLoginSuccess(true);
      setStatusMessage(`Authenticated via ${provider}! Developer session active.`);
    }, 1500);
  };

  return (
    <div className="min-h-screen bg-black text-white flex flex-col selection:bg-[#f4058d] selection:text-white font-sans relative overflow-x-hidden">
      {/* Background Video Layer */}
      <div className="fixed inset-0 w-full h-full -z-10 overflow-hidden pointer-events-none" id="login-bg-video-container">
        <video
          ref={videoRef}
          id="login-bg-video"
          src="https://res.cloudinary.com/qgjrcezq/video/upload/v1788283350/dcdf55ab2611da99a7a025bac7ee9415.mp4"
          autoPlay
          loop
          muted
          playsInline
          className="w-full h-full object-cover object-center"
        />
        {/* Vignette Overlay for maximum readability */}
        <div className="absolute inset-0 bg-black/60 sm:bg-black/50 backdrop-blur-[1px] pointer-events-none" />
        <div className="absolute inset-0 bg-gradient-to-t from-black via-transparent to-black/70 pointer-events-none" />
      </div>

      {/* Top Header */}
      <header className="w-full pt-6 sm:pt-8 pb-4 px-6 sm:px-10 lg:px-16 relative z-10" id="login-header">
        <div className="max-w-[1400px] mx-auto flex items-center justify-between">
          {/* Brand Logo (click returns home) */}
          <button
            onClick={onBackToHome}
            id="login-brand-logo"
            className="text-white font-extrabold text-2xl sm:text-3xl tracking-tight hover:opacity-90 transition-opacity flex items-center gap-2 group cursor-pointer"
          >
            <span>HAPR</span>
            <span className="text-[10px] tracking-widest uppercase font-mono px-2 py-0.5 rounded-full border border-white/20 bg-black/40 text-neutral-400 group-hover:text-white group-hover:border-[#f4058d]/50 transition-colors">
              Console
            </span>
          </button>

          {/* Return CTA */}
          <button
            id="btn-back-to-home"
            onClick={onBackToHome}
            className="px-4 sm:px-5 py-2 text-xs font-semibold tracking-wider text-neutral-300 hover:text-white uppercase rounded-lg border border-white/15 hover:border-white/40 bg-black/40 backdrop-blur-md transition-all duration-200 cursor-pointer flex items-center gap-2"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            <span>Back to Demo</span>
          </button>
        </div>
      </header>

      {/* Main Authentication Container */}
      <main className="flex-1 flex items-center justify-center px-4 sm:px-6 py-10 relative z-10">
        <div className="w-full max-w-[480px]">
          
          {/* Floating Glassmorphic Authentication Card */}
          <div
            id="auth-card"
            className={`bg-black/75 backdrop-blur-xl border rounded-2xl p-6 sm:p-8 shadow-[0_0_50px_rgba(0,0,0,0.8)] relative overflow-hidden transition-all duration-500 ${
              loginSuccess
                ? 'border-emerald-500/40 shadow-[0_0_35px_rgba(16,185,129,0.15)]'
                : isLoading
                ? 'border-[#f4058d]/40 shadow-[0_0_35px_rgba(244,5,141,0.2)]'
                : 'border-white/15'
            }`}
          >
            {/* Top Accent Gradient Border */}
            <div 
              className={`absolute top-0 left-0 right-0 h-[2px] bg-gradient-to-r transition-all duration-500 ${
                loginSuccess
                  ? 'from-transparent via-emerald-400 to-transparent opacity-90'
                  : isLoading
                  ? 'from-transparent via-[#f4058d] to-transparent opacity-100 animate-pulse'
                  : 'from-transparent via-[#f4058d] to-transparent opacity-80'
              }`} 
            />

            {/* Card Header with Dot Matrix Icon */}
            <div className="flex flex-col items-center text-center mb-6">
              <div className="mb-3 transition-transform duration-300 transform hover:scale-105">
                <DotPyramid isActive={isLoading || loginSuccess} />
              </div>
              <h1 className="text-2xl sm:text-3xl font-extrabold tracking-tight text-white mb-1.5 flex items-center justify-center gap-2">
                <span>{isSignUp ? 'Create HAPR Account' : 'Welcome to HAPR'}</span>
                {loginSuccess && (
                  <span className="animate-in fade-in zoom-in duration-300">
                    <CheckCircle2 className="w-5 h-5 text-emerald-400 inline" />
                  </span>
                )}
              </h1>
              <p className="text-neutral-400 text-xs sm:text-[13px] max-w-sm">
                {isSignUp
                  ? 'Get instant access to automated hierarchical patch synthesis and benchmarks.'
                  : 'Enter your credentials to access the automated program repair harness.'}
              </p>
            </div>

            {/* Sign In / Sign Up Mode Switcher */}
            <div className="flex rounded-lg bg-white/[0.06] p-1 mb-6 border border-white/10" id="auth-mode-toggle">
              <button
                type="button"
                onClick={() => {
                  if (isLoading) return;
                  setIsSignUp(false);
                  setLoginSuccess(false);
                  setStatusMessage('');
                }}
                className={`flex-1 py-2 text-xs font-semibold uppercase tracking-wider rounded-md transition-all cursor-pointer ${
                  !isSignUp
                    ? 'bg-[#f4058d] text-white shadow-[0_0_15px_rgba(244,5,141,0.5)]'
                    : 'text-neutral-400 hover:text-white'
                }`}
              >
                Sign In
              </button>
              <button
                type="button"
                onClick={() => {
                  if (isLoading) return;
                  setIsSignUp(true);
                  setLoginSuccess(false);
                  setStatusMessage('');
                }}
                className={`flex-1 py-2 text-xs font-semibold uppercase tracking-wider rounded-md transition-all cursor-pointer ${
                  isSignUp
                    ? 'bg-[#f4058d] text-white shadow-[0_0_15px_rgba(244,5,141,0.5)]'
                    : 'text-neutral-400 hover:text-white'
                }`}
              >
                Create Account
              </button>
            </div>

            {/* Status / Feedback Banner */}
            {statusMessage && (
              <div
                className={`mb-5 p-3 rounded-xl text-xs font-mono flex items-center gap-2.5 border transition-all duration-300 animate-in fade-in slide-in-from-top-2 ${
                  loginSuccess
                    ? 'bg-emerald-950/70 border-emerald-500/50 text-emerald-300 shadow-[0_0_15px_rgba(16,185,129,0.2)]'
                    : 'bg-[#f4058d]/10 border-[#f4058d]/30 text-[#f4058d] shadow-[0_0_15px_rgba(244,5,141,0.15)]'
                }`}
              >
                {loginSuccess ? (
                  <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0 animate-bounce" />
                ) : (
                  <Loader2 className="w-4 h-4 text-[#f4058d] animate-spin shrink-0" />
                )}
                <span className="flex-1">{statusMessage}</span>
              </div>
            )}

            {/* Main Form */}
            <form onSubmit={handleSubmit} className="space-y-4" id="login-form">
              {isSignUp && (
                <div className="space-y-1.5 animate-in fade-in duration-200">
                  <div className="flex items-center justify-between">
                    <label className="block text-xs font-semibold text-neutral-300 uppercase tracking-wider">
                      Full Name
                    </label>
                    {loginSuccess && fullName && (
                      <span className="text-[11px] text-emerald-400 flex items-center gap-1 font-mono">
                        <Check className="w-3 h-3" /> Verified
                      </span>
                    )}
                  </div>
                  <div className="relative">
                    <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-neutral-400">
                      <User className="w-4 h-4" />
                    </div>
                    <input
                      type="text"
                      required
                      disabled={isLoading || loginSuccess}
                      value={fullName}
                      onChange={(e) => setFullName(e.target.value)}
                      placeholder="Dr. Alan Turing"
                      className={`w-full bg-black/60 rounded-xl pl-10 pr-10 py-2.5 text-sm placeholder-neutral-500 outline-none transition-all duration-300 ${
                        loginSuccess && fullName
                          ? 'border border-emerald-500/50 text-emerald-200 bg-emerald-950/20 shadow-[0_0_10px_rgba(16,185,129,0.15)]'
                          : isLoading
                          ? 'border border-[#f4058d]/50 text-white bg-black/70'
                          : 'border border-white/15 focus:border-[#f4058d] focus:ring-1 focus:ring-[#f4058d] text-white'
                      }`}
                    />
                    {/* Subtle Inline State Spinner / Success Icon */}
                    <div className="absolute inset-y-0 right-0 pr-3.5 flex items-center pointer-events-none">
                      {isLoading && fullName ? (
                        <Loader2 className="w-4 h-4 text-[#f4058d] animate-spin opacity-80" />
                      ) : loginSuccess && fullName ? (
                        <div className="w-5 h-5 rounded-full bg-emerald-500/20 border border-emerald-400/60 flex items-center justify-center animate-in zoom-in duration-300">
                          <Check className="w-3 h-3 text-emerald-400" />
                        </div>
                      ) : null}
                    </div>
                  </div>
                </div>
              )}

              {/* Email Input Field */}
              <div className="space-y-1.5">
                <div className="flex items-center justify-between">
                  <label className="block text-xs font-semibold text-neutral-300 uppercase tracking-wider">
                    Developer Email
                  </label>
                  {loginSuccess && email && (
                    <span className="text-[11px] text-emerald-400 flex items-center gap-1 font-mono">
                      <Check className="w-3 h-3" /> Validated
                    </span>
                  )}
                </div>
                <div className="relative">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-neutral-400">
                    <Mail className="w-4 h-4" />
                  </div>
                  <input
                    type="email"
                    required
                    disabled={isLoading || loginSuccess}
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="researcher@lab.org"
                    className={`w-full bg-black/60 rounded-xl pl-10 pr-10 py-2.5 text-sm placeholder-neutral-500 outline-none transition-all duration-300 ${
                      loginSuccess
                        ? 'border border-emerald-500/50 text-emerald-200 bg-emerald-950/20 shadow-[0_0_12px_rgba(16,185,129,0.15)]'
                        : isLoading
                        ? 'border border-[#f4058d]/50 text-white bg-black/70 animate-pulse'
                        : 'border border-white/15 focus:border-[#f4058d] focus:ring-1 focus:ring-[#f4058d] text-white'
                    }`}
                  />
                  {/* Subtle Inline State Spinner / Success Icon */}
                  <div className="absolute inset-y-0 right-0 pr-3.5 flex items-center pointer-events-none">
                    {isLoading ? (
                      <Loader2 className="w-4 h-4 text-[#f4058d] animate-spin opacity-80" />
                    ) : loginSuccess ? (
                      <div className="w-5 h-5 rounded-full bg-emerald-500/20 border border-emerald-400/60 flex items-center justify-center animate-in zoom-in duration-300">
                        <Check className="w-3 h-3 text-emerald-400" />
                      </div>
                    ) : null}
                  </div>
                </div>
              </div>

              {/* Password Input Field */}
              <div className="space-y-1.5">
                <div className="flex items-center justify-between">
                  <label className="block text-xs font-semibold text-neutral-300 uppercase tracking-wider">
                    Password / API Key
                  </label>
                  {!isSignUp && (
                    <button
                      type="button"
                      disabled={isLoading || loginSuccess}
                      onClick={() => alert('Password reset link sent to your registered academic/developer email.')}
                      className="text-[11px] text-[#f4058d] hover:underline cursor-pointer"
                    >
                      Forgot token?
                    </button>
                  )}
                  {loginSuccess && (
                    <span className="text-[11px] text-emerald-400 flex items-center gap-1 font-mono">
                      <Check className="w-3 h-3" /> Token Authenticated
                    </span>
                  )}
                </div>
                <div className="relative">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-neutral-400">
                    <Lock className="w-4 h-4" />
                  </div>
                  <input
                    type={showPassword ? 'text' : 'password'}
                    required
                    disabled={isLoading || loginSuccess}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="••••••••••••"
                    className={`w-full bg-black/60 rounded-xl pl-10 pr-16 py-2.5 text-sm placeholder-neutral-500 outline-none transition-all duration-300 ${
                      loginSuccess
                        ? 'border border-emerald-500/50 text-emerald-200 bg-emerald-950/20 shadow-[0_0_12px_rgba(16,185,129,0.15)]'
                        : isLoading
                        ? 'border border-[#f4058d]/50 text-white bg-black/70 animate-pulse'
                        : 'border border-white/15 focus:border-[#f4058d] focus:ring-1 focus:ring-[#f4058d] text-white'
                    }`}
                  />
                  
                  {/* Password Controls & Subtle Spinner */}
                  <div className="absolute inset-y-0 right-0 pr-3.5 flex items-center gap-2">
                    {isLoading ? (
                      <Loader2 className="w-4 h-4 text-[#f4058d] animate-spin opacity-80" />
                    ) : loginSuccess ? (
                      <div className="w-5 h-5 rounded-full bg-emerald-500/20 border border-emerald-400/60 flex items-center justify-center animate-in zoom-in duration-300">
                        <Check className="w-3 h-3 text-emerald-400" />
                      </div>
                    ) : (
                      <button
                        type="button"
                        onClick={() => setShowPassword(!showPassword)}
                        className="text-neutral-400 hover:text-white transition-colors cursor-pointer"
                      >
                        {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                      </button>
                    )}
                  </div>
                </div>
              </div>

              {/* Submit CTA with Animated States */}
              <button
                type="submit"
                id="btn-auth-submit"
                disabled={isLoading || loginSuccess}
                className={`w-full mt-2 py-3 px-4 text-xs sm:text-sm font-bold uppercase tracking-wider rounded-xl transition-all duration-300 cursor-pointer active:scale-95 flex items-center justify-center gap-2 relative overflow-hidden ${
                  loginSuccess
                    ? 'bg-emerald-500 hover:bg-emerald-600 text-white shadow-[0_0_30px_rgba(16,185,129,0.5)] ring-2 ring-emerald-400/50'
                    : isLoading
                    ? 'bg-[#f4058d]/90 text-white shadow-[0_0_25px_rgba(244,5,141,0.5)] cursor-wait ring-2 ring-[#f4058d]/40 animate-pulse'
                    : 'bg-[#f4058d] hover:bg-[#e00480] text-white shadow-[0_0_25px_rgba(244,5,141,0.5)] hover:shadow-[0_0_30px_rgba(244,5,141,0.75)]'
                }`}
              >
                {isLoading ? (
                  <>
                    <Loader2 className="w-4 h-4 animate-spin" />
                    <span>Validating Credentials...</span>
                  </>
                ) : loginSuccess ? (
                  <>
                    <CheckCircle2 className="w-4 h-4 text-white animate-in zoom-in duration-200" />
                    <span>Access Granted • Verified</span>
                  </>
                ) : isSignUp ? (
                  <>
                    <KeyRound className="w-4 h-4" />
                    <span>Create Developer Access</span>
                  </>
                ) : (
                  <>
                    <ShieldCheck className="w-4 h-4" />
                    <span>Sign In to Console</span>
                  </>
                )}
              </button>
            </form>

            {/* Divider */}
            <div className="relative my-6">
              <div className="absolute inset-0 flex items-center">
                <div className="w-full border-t border-white/10" />
              </div>
              <div className="relative flex justify-center text-[11px] uppercase tracking-wider">
                <span className="bg-black/90 px-3 text-neutral-500">Or continue with</span>
              </div>
            </div>

            {/* Social / OAuth Integrations */}
            <div className="grid grid-cols-2 gap-3" id="oauth-buttons">
              <button
                type="button"
                disabled={isLoading || loginSuccess}
                onClick={() => handleOAuthLogin('GitHub')}
                className="flex items-center justify-center gap-2 py-2.5 px-4 bg-white/[0.05] hover:bg-white/[0.1] border border-white/15 hover:border-white/30 rounded-xl text-xs font-semibold text-neutral-200 hover:text-white transition-all cursor-pointer disabled:opacity-50"
              >
                <Github className="w-4 h-4" />
                <span>GitHub</span>
              </button>

              <button
                type="button"
                disabled={isLoading || loginSuccess}
                onClick={() => handleOAuthLogin('SSO / Terminal')}
                className="flex items-center justify-center gap-2 py-2.5 px-4 bg-white/[0.05] hover:bg-white/[0.1] border border-white/15 hover:border-white/30 rounded-xl text-xs font-semibold text-neutral-200 hover:text-white transition-all cursor-pointer disabled:opacity-50"
              >
                <Terminal className="w-4 h-4 text-[#f4058d]" />
                <span>SSO Token</span>
              </button>
            </div>

            {/* Footer Trust Badge */}
            <div className="mt-6 pt-4 border-t border-white/10 flex items-center justify-center gap-2 text-[11px] text-neutral-500 font-mono">
              <ShieldCheck className="w-3.5 h-3.5 text-[#f4058d]" />
              <span>Hierarchical Adaptive Program Repair Framework</span>
            </div>
          </div>

        </div>
      </main>
    </div>
  );
};

