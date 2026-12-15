// OpenCode plugin. Loaded from .opencode/plugins/. It forwards session and tool activity to the
// local Anything daemon, which turns it into A2UI surfaces for the Jarvis screen.
const base = () => `http://127.0.0.1:${process.env.ANYTHING_PORT ?? 7077}`;

const post = (path, body) =>
  fetch(base() + path, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) })
    .catch(() => {}); // the daemon may not be running; OpenCode must never break because of it

export const AnythingPlugin = async () => ({
  event: async ({ event }) => {
    if (['session.idle', 'session.status', 'todo.updated', 'session.error'].includes(event.type)) {
      await post('/agent-event', { type: event.type, properties: event.properties });
    }
  },
  'tool.execute.after': async (input) => {
    await post('/agent-event', { type: 'tool.execute.after', tool: input.tool });
  },
});

export default AnythingPlugin;
